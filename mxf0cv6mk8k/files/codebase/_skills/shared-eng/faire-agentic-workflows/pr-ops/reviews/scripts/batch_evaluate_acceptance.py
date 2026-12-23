#!/usr/bin/env python3
r"""
batch_evaluate_acceptance.py — run evaluate-comment-acceptance for a CSV
cohort of merged PRs.

Reads the backfill cohort CSV (columns: repo, pr_number, merge_sha, ...) and
runs `faire-agent execute-profile evaluate-comment-acceptance.yaml` for each
row, up to --max-parallel at a time.

Before evaluating, each PR's merge status is checked via `gh`; PRs that are
definitively NOT merged are skipped (evaluating an unmerged PR would judge
comments against a head SHA that never landed and pollute the acceptance-rate
stream). PRs whose status can't be determined are evaluated anyway so a
transient gh failure never silently drops a merged PR.

Each PR runs in an isolated temporary working directory so artifact paths
don't collide across concurrent runs.

Prints a JSON summary to stdout for the orchestrator's `outputs:` wiring.

Usage (standalone):
    python3 batch_evaluate_acceptance.py \\
        --csv-path backfill/cohort-2026-06.csv \\
        --mode production \\
        --max-parallel 3

Exit codes:
    0 — All PRs processed (failures are reported in the JSON summary, not
        via exit code, so the orchestrator can see results even on partial
        failure).
    1 — Fatal: could not read CSV or locate faire-agent binary.
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import csv
import json
import logging
import os
import re
import shutil
import subprocess  # nosec B404
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

# The single-PR profile lives two levels up from this script:
#   scripts/ → pr-ops/ → evaluate-comment-acceptance.yaml
_SCRIPT_DIR = Path(__file__).resolve().parent
_PROFILE = _SCRIPT_DIR.parent.parent / "evaluate-comment-acceptance.yaml"
# scripts/ → reviews/ → pr-ops/ → faire-agentic-workflows/ → checkout root
_CHECKOUT_ROOT = _SCRIPT_DIR.parents[3]


def _resolve_csv_path(csv_path: Path) -> Path:
    """Resolve the cohort CSV against the shared-eng checkout root.

    The profile documents csv_path as checkout-root-relative, but the
    executor runs this operation from an isolated working directory — a raw
    relative open() therefore fails with ENOENT even though the file exists
    in the checkout (2026-08-21: the first cohort backfill died this way).
    A path that exists as given (absolute, or relative to an operator's cwd
    when run by hand) still wins.
    """
    if csv_path.is_absolute() or csv_path.exists():
        return csv_path
    rooted = _CHECKOUT_ROOT / csv_path
    if rooted.exists():
        return rooted
    return csv_path


def _subprocess_env() -> dict[str, str]:
    """Child env with a shared Cursor model-catalog file cache.

    Each PR evaluation is a fresh short-lived faire-agent process, so
    faire-ai-client's in-process catalog cache is always cold and every
    subprocess would pay one live ListModels against the same 30/minute
    Cursor quota that CreateAgent draws from. Pointing every subprocess at
    one host-wide cache dir makes that one fetch per TTL for the whole
    batch. An executor-provided CURSOR_MODEL_CATALOG_CACHE_DIR wins.
    """
    env = dict(os.environ)
    if not env.get("CURSOR_MODEL_CATALOG_CACHE_DIR", "").strip():
        cache_dir = Path(tempfile.gettempdir()) / "faire-ai-cursor-catalog-cache"
        try:
            cache_dir.mkdir(parents=True, exist_ok=True)
        except OSError:
            return env
        env["CURSOR_MODEL_CATALOG_CACHE_DIR"] = str(cache_dir)
    return env


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _find_faire_agent() -> str:
    """Locate the faire-agent binary.

    Search order:
      1. `faire-agent` on PATH (standard executor environment).
      2. The binary that launched this Python process's parent process
         (handles the case where the executor wraps the binary but doesn't
         put it on PATH).
    """
    binary = shutil.which("faire-agent")
    if binary:
        return binary
    raise RuntimeError(
        "fare-agent binary not found on PATH. "
        "Ensure faire-agent is installed and on PATH before running this script."
    )


def _is_merged(repo: str, pr_number: int) -> bool | None:
    """Return the PR's merge status.

    True  — the PR is merged (safe to evaluate).
    False — gh succeeded and the PR is definitively NOT merged (skip it:
            evaluating an unmerged PR pollutes the acceptance-rate stream
            with verdicts judged against a head SHA that never landed).
    None  — merge status could not be determined (gh missing/errored); the
            caller evaluates anyway so a transient gh failure never silently
            drops a genuinely merged PR.
    """
    # Resolve the absolute gh path (avoids a partial-executable-path finding
    # and means "gh not installed" cleanly returns None → evaluate anyway).
    gh_bin = shutil.which("gh")
    if gh_bin is None:
        return None
    try:
        result = subprocess.run(  # nosec B603
            [
                gh_bin,
                "pr",
                "view",
                str(pr_number),
                "--repo",
                f"Faire/{repo}",
                "--json",
                "mergedAt",
                "--jq",
                ".mergedAt",
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
    except Exception:  # noqa: BLE001
        return None
    if result.returncode != 0:
        return None
    value = (result.stdout or "").strip()
    if value and value != "null":
        return True
    return False


def _run_one(
    *,
    faire_agent: str,
    profile: Path,
    repo: str,
    pr_number: int,
    merge_sha: str,
    mode: str,
    env: dict[str, str] | None = None,
) -> dict[str, Any]:
    """Run evaluate-comment-acceptance for one PR in an isolated temp dir."""
    with tempfile.TemporaryDirectory(
        prefix=f"acceptance_{repo}_{pr_number}_"
    ) as tmpdir:
        cmd = [
            faire_agent,
            "execute-profile",
            str(profile),
            "--working-dir",
            tmpdir,
            "--template-var",
            f"repo={repo}",
            "--template-var",
            f"pr_number={pr_number}",
            "--template-var",
            f"merge_sha={merge_sha}",
            "--template-var",
            f"mode={mode}",
        ]
        try:
            result = subprocess.run(  # nosec B603
                cmd,
                capture_output=True,
                text=True,
                timeout=900,  # 15 min per PR; p99 is ~10 min for large diffs
                env=env,
            )
            combined = (result.stdout or "") + (result.stderr or "")
            success = result.returncode == 0 and _run_output_is_clean(combined)
            # Capture a 400-char diagnostic tail without flooding the batch
            # summary. On failure use the combined output — the failure
            # signal (execution summary, Graph execution error) is often on
            # stdout with an empty stderr.
            stderr_tail = ((result.stderr or "") if success else combined).strip()[
                -400:
            ]
        except subprocess.TimeoutExpired:
            success = False
            stderr_tail = "TIMEOUT after 900s"
        except Exception as exc:  # noqa: BLE001
            success = False
            stderr_tail = str(exc)[:400]

    return {
        "repo": repo,
        "pr_number": pr_number,
        "merge_sha": merge_sha,
        "success": success,
        "stderr_tail": stderr_tail,
    }


# `faire-agent execute-profile` exits 0 even when operations inside the run
# FAIL (only input/load errors exit nonzero), so the exit code alone reported
# 178 key-less 4-second failures as successes on 2026-08-21. The CLI always
# prints its own execution summary last; require it to show zero failed ops.
_SUMMARY_MARKER = "Profile execution summary"
_SUMMARY_FAILED_RE = re.compile(r"Failed:\s*(\d+)")


def _run_output_is_clean(output: str) -> bool:
    """True when the profile run's own summary reports zero failed ops.

    The count is read from the FINAL execution-summary section only — an
    incidental "Failed: 0" earlier in the stream (per-op logs, prompts
    echoed into output) must not mask a summary that reports failures. A
    missing summary (crash, truncation) or a "Graph execution error" line
    is a failure — a run only counts as succeeded on positive evidence.
    """
    if "Graph execution error" in output:
        return False
    summary_start = output.rfind(_SUMMARY_MARKER)
    if summary_start == -1:
        return False
    match = _SUMMARY_FAILED_RE.search(output, summary_start)
    return match is not None and match.group(1) == "0"


def _load_cohort(csv_path: Path) -> list[dict[str, str]]:
    csv_path = _resolve_csv_path(csv_path)
    try:
        with csv_path.open(encoding="utf-8", newline="") as f:
            rows = list(csv.DictReader(f))
    except OSError as err:
        raise ValueError(f"Failed to read CSV {csv_path}: {err}") from err
    required = {"repo", "pr_number", "merge_sha"}
    if rows and not required.issubset(rows[0].keys()):
        missing = required - set(rows[0].keys())
        raise ValueError(f"CSV is missing required columns: {missing}")
    return rows


def run_batch(
    *,
    csv_path: Path,
    profile: Path,
    mode: str,
    max_parallel: int,
    faire_agent: str,
) -> dict[str, Any]:
    loaded = _load_cohort(csv_path)
    logger.info("Loaded %d PRs from %s", len(loaded), csv_path)

    # Guard: only evaluate merged PRs. The live merge-webhook trigger already
    # checks merged_at, but a backfill cohort can contain closed/open PRs;
    # evaluating those emits verdicts against a non-merge head SHA and skews
    # the acceptance rate. Skip any PR gh reports as definitively not merged.
    rows: list[dict[str, str]] = []
    skipped_unmerged: list[dict[str, Any]] = []
    with ThreadPoolExecutor(max_workers=max_parallel) as pool:
        status = {
            pool.submit(_is_merged, row["repo"], int(float(row["pr_number"]))): row
            for row in loaded
        }
        for future in as_completed(status):
            row = status[future]
            merged = future.result()
            if merged is False:
                skipped_unmerged.append(
                    {"repo": row["repo"], "pr_number": int(float(row["pr_number"]))}
                )
                logger.warning(
                    "SKIP (not merged): %s#%s", row["repo"], row["pr_number"]
                )
            else:
                if merged is None:
                    logger.warning(
                        "merge status unknown for %s#%s; evaluating anyway",
                        row["repo"],
                        row["pr_number"],
                    )
                rows.append(row)
    if skipped_unmerged:
        logger.info(
            "Skipped %d non-merged PR(s) before evaluation", len(skipped_unmerged)
        )

    succeeded: list[dict[str, Any]] = []
    failed: list[dict[str, Any]] = []

    subprocess_env = _subprocess_env()
    with ThreadPoolExecutor(max_workers=max_parallel) as pool:
        futures = {
            pool.submit(
                _run_one,
                faire_agent=faire_agent,
                profile=profile,
                repo=row["repo"],
                pr_number=int(float(row["pr_number"])),
                merge_sha=row["merge_sha"],
                mode=mode,
                env=subprocess_env,
            ): row
            for row in rows
        }
        total = len(futures)
        for done_idx, future in enumerate(as_completed(futures), 1):
            result = future.result()
            if result["success"]:
                succeeded.append(result)
                logger.info(
                    "[%d/%d] ✅ %s#%s",
                    done_idx,
                    total,
                    result["repo"],
                    result["pr_number"],
                )
            else:
                failed.append(result)
                logger.error(
                    "[%d/%d] ❌ %s#%s — %s",
                    done_idx,
                    total,
                    result["repo"],
                    result["pr_number"],
                    result["stderr_tail"][-200:],
                )

    return {
        "loaded": len(loaded),
        "skipped_unmerged": len(skipped_unmerged),
        "skipped_unmerged_prs": skipped_unmerged,
        "total": len(rows),
        "succeeded": len(succeeded),
        "failed": len(failed),
        "failed_prs": [
            {"repo": r["repo"], "pr_number": r["pr_number"]} for r in failed
        ],
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--csv-path",
        required=True,
        type=Path,
        help="Path to the backfill cohort CSV (repo, pr_number, merge_sha, ...).",
    )
    parser.add_argument(
        "--mode",
        default="production",
        choices=("production", "shadow", "local"),
        help="Verdict output mode passed to evaluate-comment-acceptance.",
    )
    parser.add_argument(
        "--max-parallel",
        type=int,
        default=3,
        help="Maximum concurrent PR evaluations (default 3).",
    )
    parser.add_argument(
        "--profile",
        type=Path,
        default=_PROFILE,
        help=(
            "Path to evaluate-comment-acceptance.yaml. "
            "Defaults to the sibling profile in the same pr-ops directory."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        faire_agent = _find_faire_agent()
    except RuntimeError as err:
        logger.error("%s", err)
        return 1

    if not args.profile.exists():
        logger.error("Profile not found: %s", args.profile)
        return 1

    logger.info("Using faire-agent: %s", faire_agent)
    logger.info("Profile: %s", args.profile)
    logger.info("Mode: %s | max_parallel: %d", args.mode, args.max_parallel)

    try:
        summary = run_batch(
            csv_path=args.csv_path,
            profile=args.profile,
            mode=args.mode,
            max_parallel=args.max_parallel,
            faire_agent=faire_agent,
        )
    except ValueError as err:
        logger.error("%s", err)
        return 1

    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")

    logger.info(
        "Done: %d succeeded, %d failed out of %d evaluated "
        "(%d loaded, %d skipped as non-merged)",
        summary["succeeded"],
        summary["failed"],
        summary["total"],
        summary["loaded"],
        summary["skipped_unmerged"],
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
