#!/usr/bin/env python3
r"""
fetch_sha_metadata.py — Fetch SHA-input mode metadata artifacts entirely
from `git` subprocesses.

Mirrors the artifact contract of `fetch_pr_metadata.py` but reads
its inputs as a frozen `(base_sha, commit_sha)` pair and emits artifacts
identical in shape to the PR-mode equivalents:

  --diff-out           `git diff <base>..<head>` (branch-style; produces
                       a coherent full-state diff for squash-merge SHAs
                       on `main` and merge-commit SHAs on multi-commit
                       branches alike).
  --changed-files-out  `git diff --name-only <base>..<head>`, lexically
                       sorted, newline-delimited, trailing newline.
  --changed-lines-out  optional. When set, writes changed_lines.json — every
                       post-image `+` line from the same `git diff <base>..<head>`
                       window (SHA mode has no incremental prior-review anchor),
                       plus every pre-image `-` line under `deleted`.
                       The orchestrator always passes this path; omitting it is
                       for external/manual callers that do not need the artifact.
  --summary-out        `pr_summary.json` with full schema parity to PR
                       mode. PR-only fields (`number`, `state`, `url`,
                       `base_ref`, `head_ref`) are explicitly `null`.
                       Git-derivable fields are populated from
                       `git show`, `git diff --shortstat`, and
                       `git rev-list --count`.
  --comments-out       `pr_comments.json` is always
                       `{"review_comments": [], "issue_comments": []}`.
                       No GitHub API call is made — looking up the
                       owning PR for a SHA would defeat the eval-isolation
                       goal of the historical-analysis pipeline.
  --pr-full-diff-out   optional. The whole diff again: SHA mode has no
                       incremental round, so it equals `--diff-out`. Written
                       so prompts read the same artifact in both modes.
  --pr-base-files-out  optional directory, always cleared. Then holds each
                       changed file as it was at `<base>` (an ancestor of
                       `<head>`, so it is also the merge base), staged by
                       `snapshot_files.stage_snapshot`.

Edge cases:
  - Empty diff (`base == head`) produces an empty `pr.diff`, an empty
    `changed_files.txt`, and a summary with zero counts. The downstream
    pipeline already handles zero-finding runs.
  - Merge-commit head is handled implicitly by the explicit base —
    `git diff <base>..<merge_sha>` produces the merged-in branch's full
    content. No special-case logic.
  - Unreachable SHA — `git diff` / `git show` will fail; surfaced as
    the script's stderr.

Inputs are expected to be canonical full-hex SHAs (the upstream
`checkout_sha` op canonicalizes via `git rev-parse`). This script does
not re-canonicalize: rev-parse is idempotent on full hex but doing it
again wastes a subprocess and obscures the contract that this script
reads from the canonicalized output of `checkout_sha`.

Usage:
    python3 fetch_sha_metadata.py --commit-sha <sha> --base-sha <sha> \\
                                  --diff-out <path> \\
                                  --changed-files-out <path> \\
                                  [--changed-lines-out <path>] \\
                                  --summary-out <path> \\
                                  --comments-out <path>

Exit codes:
    0 — Success.
    1 — `git` subprocess failed, write failure, or invalid arguments.
"""

from __future__ import annotations

import argparse
import datetime
import json
import logging
import re
import subprocess  # nosec B404
import sys
from pathlib import Path
from typing import Any

from diff_changed_lines import (
    parse_changed_new_lines,
    parse_deleted_old_lines,
    serialize_changed_lines,
)
from gate_eligible_comments import with_derived_slices
from snapshot_files import stage_snapshot_or_skip, write_text_or_skip

logger = logging.getLogger(__name__)

# Sentinel separator for splitting multi-field `git show` output.
# `git show -s --format=...` runs once for each metadata flavor we need;
# kept as separate calls (rather than a single `--format` with a separator)
# because subject/body can contain arbitrary printable bytes.


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(argv: list[str]) -> subprocess.CompletedProcess[str]:
    # A diff can carry bytes that are not UTF-8 (for example a Windows-1252
    # source file); replace them rather than fail the review. The encoding is
    # explicit so that the result does not depend on the locale.
    return subprocess.run(  # nosec B603
        argv,
        check=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        capture_output=True,
    )


def _git_diff(base_sha: str, commit_sha: str) -> str:
    return _run(["git", "diff", f"{base_sha}..{commit_sha}"]).stdout


def _git_changed_files(base_sha: str, commit_sha: str) -> list[str]:
    result = _run(["git", "diff", "--name-only", f"{base_sha}..{commit_sha}"]).stdout
    return sorted(line for line in result.splitlines() if line.strip())


def _git_shortstat(base_sha: str, commit_sha: str) -> tuple[int, int, int]:
    """Parse `git diff --shortstat`. Returns (changed_files, additions, deletions).

    `--shortstat` output shapes:
      - empty diff: empty string.
      - "<n> file changed, <n> insertion(+)"
      - "<n> files changed, <n> insertions(+), <n> deletions(-)"
      - "<n> files changed, <n> deletions(-)"  (deletions-only)
    """
    raw = _run(
        ["git", "diff", "--shortstat", f"{base_sha}..{commit_sha}"]
    ).stdout.strip()
    if not raw:
        return (0, 0, 0)

    files_match = re.search(r"(\d+)\s+files?\s+changed", raw)
    additions_match = re.search(r"(\d+)\s+insertions?\(\+\)", raw)
    deletions_match = re.search(r"(\d+)\s+deletions?\(-\)", raw)

    files = int(files_match.group(1)) if files_match else 0
    additions = int(additions_match.group(1)) if additions_match else 0
    deletions = int(deletions_match.group(1)) if deletions_match else 0
    return (files, additions, deletions)


def _git_commit_count(base_sha: str, commit_sha: str) -> int:
    raw = _run(
        ["git", "rev-list", "--count", f"{base_sha}..{commit_sha}"]
    ).stdout.strip()
    return int(raw or "0")


def _git_show_field(commit_sha: str, format_spec: str) -> str:
    """Run `git show -s --format=<spec> <sha>` and return raw stdout."""
    return _run(["git", "show", "-s", f"--format={format_spec}", commit_sha]).stdout


def _utc_now_iso_z() -> str:
    """Clock seam — tests monkeypatch this to pin `fetched_at`."""
    return datetime.datetime.now(datetime.UTC).strftime("%Y-%m-%dT%H:%M:%SZ")


def _build_summary(
    *,
    base_sha: str,
    commit_sha: str,
    title: str,
    author: str,
    body: str,
    changed_files_count: int,
    additions: int,
    deletions: int,
    commit_count: int,
) -> dict[str, Any]:
    """Construct `pr_summary.json` with full schema parity to PR mode.

    PR-only fields (`number`, `state`, `url`, `base_ref`, `head_ref`) are
    explicitly `null` so downstream consumers see the same keys with null
    values where the metadata genuinely doesn't exist; no branch-on-mode
    logic is required anywhere downstream.
    """
    return {
        "number": None,
        "title": title,
        "author": author,
        "state": None,
        "url": None,
        "body": body if body else None,
        "base_ref": None,
        "base_sha": base_sha,
        "head_ref": None,
        "head_sha": commit_sha,
        "changed_files_count": changed_files_count,
        "additions": additions,
        "deletions": deletions,
        "commit_count": commit_count,
        "fetched_at": _utc_now_iso_z(),
    }


def _empty_comments() -> dict[str, Any]:
    """`pr_comments.json` shape in SHA mode — always empty.

    No GitHub API call is made. Looking up the owning PR for a SHA to
    fetch its comments is explicitly out of scope (it would defeat the
    eval-isolation goal). The dedup stage handles empty comments
    naturally — there is nothing to compare against.

    Built through `with_derived_slices` so the key set matches what
    `fetch_pr_metadata` writes. `apply_dedup_filter` runs in SHA mode too and
    is told to read `dedup_pool` and nothing else; if this file omitted that
    key, every SHA-mode dedup run would be missing its declared input.
    """
    return with_derived_slices({"review_comments": [], "issue_comments": []})


def _write_file(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def fetch(
    *,
    commit_sha: str,
    base_sha: str,
    diff_out: Path,
    changed_files_out: Path,
    summary_out: Path,
    comments_out: Path,
    changed_lines_out: Path | None = None,
    pr_full_diff_out: Path | None = None,
    pr_base_files_out: Path | None = None,
) -> None:
    diff = _git_diff(base_sha, commit_sha)
    changed_files = _git_changed_files(base_sha, commit_sha)
    files_count, additions, deletions = _git_shortstat(base_sha, commit_sha)
    commit_count = _git_commit_count(base_sha, commit_sha)

    title = _git_show_field(commit_sha, "%s").rstrip("\n")
    author = _git_show_field(commit_sha, "%an").rstrip("\n")
    body = _git_show_field(commit_sha, "%b").rstrip("\n")

    summary = _build_summary(
        base_sha=base_sha,
        commit_sha=commit_sha,
        title=title,
        author=author,
        body=body,
        changed_files_count=files_count,
        additions=additions,
        deletions=deletions,
        commit_count=commit_count,
    )

    _write_file(diff_out, diff)
    _write_file(
        changed_files_out, "\n".join(changed_files) + "\n" if changed_files else ""
    )
    if changed_lines_out is not None:
        _write_file(
            changed_lines_out,
            serialize_changed_lines(
                parse_changed_new_lines(diff), parse_deleted_old_lines(diff)
            ),
        )
    _write_file(summary_out, json.dumps(summary, indent=2) + "\n")
    _write_file(comments_out, json.dumps(_empty_comments(), indent=2) + "\n")
    # Optional evidence for `grade_finding`: a failure here never fails the run.
    if pr_full_diff_out is not None:
        write_text_or_skip(pr_full_diff_out, diff)
    if pr_base_files_out is not None:
        stage_snapshot_or_skip(pr_base_files_out, base_sha, changed_files, commit_sha)


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--commit-sha", required=True)
    parser.add_argument("--base-sha", required=True)
    parser.add_argument("--diff-out", required=True, type=Path)
    parser.add_argument("--changed-files-out", required=True, type=Path)
    parser.add_argument(
        "--changed-lines-out",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path for changed_lines.json. Written when provided; "
            "omitted for external/manual callers that only need the legacy "
            "four artifacts."
        ),
    )
    parser.add_argument("--summary-out", required=True, type=Path)
    parser.add_argument("--comments-out", required=True, type=Path)
    parser.add_argument(
        "--pr-full-diff-out",
        required=False,
        type=Path,
        default=None,
        help="Optional path for the whole diff (equal to --diff-out in SHA mode).",
    )
    parser.add_argument(
        "--pr-base-files-out",
        required=False,
        type=Path,
        default=None,
        help="Optional directory, always cleared, for the changed files at <base>.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        fetch(
            commit_sha=args.commit_sha,
            base_sha=args.base_sha,
            diff_out=args.diff_out,
            changed_files_out=args.changed_files_out,
            changed_lines_out=args.changed_lines_out,
            summary_out=args.summary_out,
            comments_out=args.comments_out,
            pr_full_diff_out=args.pr_full_diff_out,
            pr_base_files_out=args.pr_base_files_out,
        )
    except subprocess.CalledProcessError as e:
        logger.error(
            "subprocess failed: %s\nstderr: %s",
            " ".join(e.cmd),
            (e.stderr or "").strip(),
        )
        return 1
    except (OSError, ValueError):
        logger.exception("Failed to parse or write SHA metadata")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during SHA metadata fetch")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
