#!/usr/bin/env python3
"""
adapter.py — ReviewBench entrypoint for Faire Review.

ReviewBench starts one container per pull request and runs this file. It runs
code-review-orchestrator.yaml in SHA mode (`mode=local`) on the checkout at
/work/repo, then converts the surviving findings to the ReviewBench findings
file. The contract is AGENT_CONTRACT.md in review-bench/ReviewBench.

Environment (set by ReviewBench):
    RB_NWO, RB_PR_NUMBER, RB_BASE, RB_HEAD, RB_AGENT, RB_PR_JSON, RB_OUT
    RB_REPO            Checkout to review. Default: /work/repo.
    ANTHROPIC_API_KEY  Reviewer credential, read by faire-agent.

Outputs:
    RB_OUT                    The findings file.
    <folder of RB_OUT>/run.json
                              Duration, cost and finding counts of this run,
                              for the offline runner (run.sh). ReviewBench
                              ignores it.
    stderr                    faire-agent output and adapter progress.

Exit codes:
    0  The findings file is written (it can have no findings).
    1  The review failed. ReviewBench retries the pull request.
"""

from __future__ import annotations

import json
import os
import re
import subprocess  # nosec B404 — runs faire-agent only
import sys
import time
from pathlib import Path
from typing import Any

_PR_OPS_DIR = Path(__file__).resolve().parents[1]
_SHARED_ENG_DIR = _PR_OPS_DIR.parents[1]
_PROFILE = _PR_OPS_DIR / "code-review-orchestrator.yaml"
_SKILLS_DIR = _SHARED_ENG_DIR / "skills"

sys.path.insert(0, str(_PR_OPS_DIR / "reviews" / "launcher"))
from faire_review import _no_hooks_env, orchestrator_artifacts  # noqa: E402


class AdapterError(Exception):
    """The review cannot produce a findings file."""


def main() -> int:
    started = time.monotonic()
    # run.json goes next to RB_OUT, so without it there is nowhere to report.
    if not os.environ.get("RB_OUT"):
        print("reviewbench adapter: RB_OUT is not set", file=sys.stderr)
        return 1
    out = Path(os.environ["RB_OUT"])
    repo_dir = Path(os.environ.get("RB_REPO", "/work/repo"))
    summary: dict[str, Any] = {
        "nwo": os.environ.get("RB_NWO"),
        "head": os.environ.get("RB_HEAD"),
    }
    try:
        head = _env("RB_HEAD")
        pr = _pr_block(Path(_env("RB_PR_JSON")), head, _env_int("RB_PR_NUMBER"))
        repo_name = _repo_name(_env("RB_NWO"))
        _link_skills(repo_dir)
        artifacts = orchestrator_artifacts(repo_dir, repo_name, head)
        returncode = _review(
            repo_dir, repo_name, _env("RB_BASE"), head, artifacts.folder
        )
        # A failed review also costs money, so read the cost before failing.
        summary["cost_usd"] = _total_cost(artifacts.folder / "operations.json")
        if returncode != 0:
            raise AdapterError(
                f"faire-agent execute-profile failed (exit {returncode})"
            )
        surviving = _read_surviving(artifacts.findings)
        result = to_findings(surviving, pr, _env("RB_AGENT"))
        summary["surviving_count"] = len(surviving)
        summary["written_count"] = len(result["findings"])
        out.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        summary["status"] = "ok"
        return 0
    except AdapterError as err:
        print(f"reviewbench adapter: {err}", file=sys.stderr)
        summary["status"] = "failed"
        summary["error"] = str(err)
        return 1
    finally:
        summary["duration_s"] = round(time.monotonic() - started, 1)
        (out.parent / "run.json").write_text(
            json.dumps(summary, indent=2) + "\n", encoding="utf-8"
        )
        print(f"reviewbench adapter: {json.dumps(summary)}", file=sys.stderr)


def to_findings(
    surviving: list[dict[str, Any]], pr: dict[str, Any], agent: str
) -> dict[str, Any]:
    """Convert orchestrator findings to the ReviewBench findings file.

    A finding without a file, a valid line range or a description cannot be
    matched by the judge, so it is left out with a warning.
    """
    findings = []
    for finding in surviving:
        path = finding.get("file_path")
        message = finding.get("description")
        lines = _line_range(finding.get("line_range"))
        if (
            not isinstance(path, str)
            or not path.strip("./")
            or not isinstance(message, str)
            or not message.strip()
            or lines is None
        ):
            print(
                f"reviewbench adapter: skipped finding {finding.get('id', '?')}: no file, line range or description",
                file=sys.stderr,
            )
            continue
        findings.append(
            {
                "file": path.removeprefix("./").lstrip("/"),
                "start_line": lines[0],
                "end_line": lines[1],
                "message": message.strip(),
                "producer": agent,
            }
        )
    return {"pr": pr, "agent": agent, "findings": findings}


def _line_range(value: Any) -> tuple[int, int] | None:
    if not isinstance(value, list) or not value or len(value) > 2:
        return None
    if not all(isinstance(n, int) and not isinstance(n, bool) and n > 0 for n in value):
        return None
    start, end = value[0], value[-1]
    return (start, end) if start <= end else (end, start)


def _pr_block(pr_json: Path, head: str, pr_number: int) -> dict[str, Any]:
    try:
        meta = json.loads(pr_json.read_text(encoding="utf-8"))
    except (OSError, ValueError) as err:
        raise AdapterError(f"cannot read {pr_json}: {err}") from None
    if not isinstance(meta, dict):
        raise AdapterError(f"{pr_json} is not a JSON object")
    return {
        "repo": meta.get("repo"),
        "pr_number": pr_number,
        "base": meta.get("base"),
        "head": head,
    }


def _repo_name(nwo: str) -> str:
    """Repository part of `owner/repo`, safe for the orchestrator's artifact paths."""
    return re.sub(r"[^A-Za-z0-9._-]", "_", nwo.rpartition("/")[2]) or "repo"


def _link_skills(repo_dir: Path) -> None:
    """Mount shared-eng skills as untracked symlinks, as the launcher does.

    A name that the repository already has wins over the shared-eng copy.
    """
    dst = repo_dir / ".agents" / "skills"
    dst.mkdir(parents=True, exist_ok=True)
    for src in sorted(_SKILLS_DIR.iterdir()):
        link = dst / src.name
        if src.is_dir() and not (link.exists() or link.is_symlink()):
            link.symlink_to(src)


def _review(repo_dir: Path, repo_name: str, base: str, head: str, folder: Path) -> int:
    """Run the orchestrator, with `--output` at `<folder>/operations.json`. Return its exit code."""
    folder.mkdir(parents=True, exist_ok=True)
    operations = folder / "operations.json"
    argv = [
        os.environ.get("FAIRE_AGENT_BIN", "faire-agent"),
        "execute-profile",
        str(_PROFILE),
        "--working-dir",
        str(repo_dir),
        "--output",
        str(operations),
        "--template-var",
        f"repo={repo_name}",
        "--template-var",
        f"commit_sha={head}",
        "--template-var",
        f"base_sha={base}",
        "--template-var",
        "mode=local",
    ]
    print(
        f"reviewbench adapter: profile={_PROFILE.name} repo={repo_name} base={base} head={head} mode=local",
        file=sys.stderr,
    )
    try:
        return subprocess.run(  # nosec B603
            argv,
            cwd=repo_dir,
            stdout=sys.stderr,
            stdin=subprocess.DEVNULL,
            env=_no_hooks_env(),
            check=False,
        ).returncode
    except OSError as err:
        raise AdapterError(f"cannot run {argv[0]}: {err}") from None


def _total_cost(operations: Path) -> float | None:
    """Cost in USD from the `--output` file, or None if it reports none.

    Normally this is the sum of the per-call costs in the top-level `results`,
    as faire-agent's own summary prints it. When the run fails with an error,
    `results` holds only that error, so the cost is the sum over the
    `operations` view instead: one entry per operation that finished (a loop's
    entry already sums its iterations). The operation that was running at the
    failure is not in it, so the cost of a failed review is a lower bound.
    """
    try:
        output = json.loads(operations.read_text(encoding="utf-8"))
        results = output.get("results") or []
        ops = list((output.get("operations") or {}).values())
    except (OSError, ValueError, AttributeError) as err:
        print(
            f"reviewbench adapter: cannot read cost from {operations}: {err}",
            file=sys.stderr,
        )
        return None
    for entries in (results, ops):
        costs = [e.get("total_cost_usd") or 0 for e in entries if isinstance(e, dict)]
        if any(costs):
            return round(sum(costs), 4)
    return None


def _read_surviving(path: Path) -> list[dict[str, Any]]:
    if not path.is_file():
        raise AdapterError(f"faire-agent finished but wrote no {path.name}")
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as err:
        raise AdapterError(f"cannot read {path}: {err}") from None
    findings = payload.get("findings") if isinstance(payload, dict) else None
    return [f for f in findings or [] if isinstance(f, dict)]


def _env(name: str) -> str:
    value = os.environ.get(name)
    if not value:
        raise AdapterError(f"{name} is not set")
    return value


def _env_int(name: str) -> int:
    value = _env(name)
    try:
        return int(value)
    except ValueError:
        raise AdapterError(f"{name} is not an integer: {value!r}") from None


if __name__ == "__main__":
    sys.exit(main())
