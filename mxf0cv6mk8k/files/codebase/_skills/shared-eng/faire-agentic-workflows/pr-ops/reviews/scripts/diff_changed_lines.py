#!/usr/bin/env python3
"""
diff_changed_lines.py — Parse a unified PR diff into post-image changed line numbers.

Returns, per repo-relative file path, the set of new-file line numbers that
correspond to added lines (`+` in the diff body, not the `+++` header). These
are the only lines a code-review finding may cite when anchoring to the PR
branch (the `b/`-side / post-image coordinate system).

Also returns, per file, the pre-image line numbers of deleted (`-`) lines.
A finding caused by deleted code anchors there with `side: "LEFT"` (the `a/`
side, which GitHub shows in red). Without these anchors, a finding about a
deletion had no eligible line, so a PR that only deletes code was always
approved even when a reviewer found a real defect.

Also owns the machine-readable `changed_lines.json` artifact used by
`merge_findings` for deterministic `out_of_diff_range` validation. That artifact
carries the true incremental (or full-review) `+` line set under `files` and
the deleted-line set under `deleted`; hunk-expanded `pr.diff` may retain
surrounding context for reviewers without widening the validation set.
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, Literal

from repo_paths import normalize_diff_path

_HUNK_RE = re.compile(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@")


ParseState = Literal["metadata", "hunk"]

# A finding with this `side` cites pre-image lines that the PR deletes.
LEFT_SIDE = "LEFT"
RIGHT_SIDE = "RIGHT"


def finding_side(finding: dict[str, Any]) -> str:
    """`LEFT` when the finding anchors on deleted lines, else `RIGHT`.

    Only an explicit, case-insensitive `"LEFT"` selects the deleted side, so a
    finding without the field keeps the post-image behavior.
    """
    side = finding.get("side")
    if isinstance(side, str) and side.strip().upper() == LEFT_SIDE:
        return LEFT_SIDE
    return RIGHT_SIDE


def _normalize_repo_path(path: str) -> str:
    # Canonical diff-side path normalization now lives in repo_paths so the
    # generated-file filter and merge_findings share it verbatim.
    return normalize_diff_path(path)


def normalize_old_diff_path(path: str) -> str:
    """Normalize a `--- a/<path>` header path to the form findings use."""
    path = path.strip()
    if len(path) >= 2 and path[0] == path[-1] == '"':
        path = path[1:-1]
    if path.startswith("a/"):
        path = path[2:]
    return _normalize_repo_path(path)


def parse_changed_new_lines(diff_text: str) -> dict[str, set[int]]:
    """Return post-image line numbers for each file's added (`+`) diff lines."""
    changed: dict[str, set[int]] = {}
    current_path: str | None = None
    new_line = 0
    state: ParseState = "metadata"

    for raw_line in diff_text.splitlines():
        if raw_line.startswith("diff --git "):
            current_path = None
            state = "metadata"
            continue

        if state == "metadata" and raw_line.startswith("+++ "):
            path = raw_line[4:]
            if path == "/dev/null":
                current_path = None
                continue
            current_path = _normalize_repo_path(path)
            changed.setdefault(current_path, set())
            continue

        if state == "metadata" and raw_line.startswith("--- "):
            continue

        if current_path is None:
            continue

        if raw_line.startswith("Binary files "):
            continue

        hunk_match = _HUNK_RE.match(raw_line)
        if hunk_match:
            state = "hunk"
            new_line = int(hunk_match.group(2))
            continue

        if raw_line.startswith("\\"):
            continue

        if state != "hunk":
            continue

        if raw_line.startswith("+"):
            changed[current_path].add(new_line)
            new_line += 1
        elif raw_line.startswith("-"):
            continue
        elif raw_line.startswith(" "):
            new_line += 1

    return changed


def parse_deleted_line_texts(diff_text: str) -> dict[str, dict[int, str]]:
    """Return pre-image line number -> text for each file's deleted (`-`) lines.

    Files are keyed by their post-image path, the path GitHub uses for review
    comments; a deleted file (`+++ /dev/null`) is keyed by its pre-image path.
    """
    deleted: dict[str, dict[int, str]] = {}
    old_path: str | None = None
    current_path: str | None = None
    old_line = 0
    state: ParseState = "metadata"

    for raw_line in diff_text.splitlines():
        if raw_line.startswith("diff --git "):
            old_path = None
            current_path = None
            state = "metadata"
            continue

        if state == "metadata" and raw_line.startswith("--- "):
            path = raw_line[4:]
            old_path = None if path == "/dev/null" else normalize_old_diff_path(path)
            continue

        if state == "metadata" and raw_line.startswith("+++ "):
            path = raw_line[4:]
            current_path = (
                old_path if path == "/dev/null" else _normalize_repo_path(path)
            )
            if current_path is not None:
                deleted.setdefault(current_path, {})
            continue

        if current_path is None:
            continue

        hunk_match = _HUNK_RE.match(raw_line)
        if hunk_match:
            state = "hunk"
            old_line = int(hunk_match.group(1))
            continue

        if state != "hunk" or raw_line.startswith("\\"):
            continue

        if raw_line.startswith("-"):
            deleted[current_path][old_line] = raw_line[1:]
            old_line += 1
        elif raw_line.startswith(" "):
            old_line += 1

    return deleted


def parse_deleted_old_lines(diff_text: str) -> dict[str, set[int]]:
    """Return pre-image line numbers for each file's deleted (`-`) diff lines."""
    return {
        path: set(lines) for path, lines in parse_deleted_line_texts(diff_text).items()
    }


def intersect_changed_lines(
    left: dict[str, set[int]], right: dict[str, set[int]]
) -> dict[str, set[int]]:
    """Return per-file line sets present in both maps (empty files omitted)."""
    out: dict[str, set[int]] = {}
    for path, lines in left.items():
        kept = lines & right.get(path, set())
        if kept:
            out[path] = kept
    return out


def _serialize_line_map(lines_by_file: dict[str, set[int]]) -> dict[str, list[int]]:
    files: dict[str, list[int]] = {}
    for path, lines in lines_by_file.items():
        if not lines:
            continue
        normalized = _normalize_repo_path(path)
        if not normalized:
            continue
        files[normalized] = sorted(set(files.get(normalized, [])) | set(lines))
    return dict(sorted(files.items()))


def serialize_changed_lines(
    changed_by_file: dict[str, set[int]],
    deleted_by_file: dict[str, set[int]] | None = None,
) -> str:
    """Serialize changed lines to the `changed_lines.json` artifact text.

    Schema: `{"files": {"<repo-relative path>": [<sorted post-image line ints>]},
    "deleted": {"<repo-relative path>": [<sorted pre-image line ints>]}}`.
    `deleted` is written only when `deleted_by_file` is given. Empty files are
    omitted; an empty map yields `{"files": {}}`.
    """
    payload: dict[str, Any] = {"files": _serialize_line_map(changed_by_file)}
    if deleted_by_file is not None:
        payload["deleted"] = _serialize_line_map(deleted_by_file)
    return json.dumps(payload, indent=2) + "\n"


def _load_artifact(path: Path) -> dict[str, Any] | None:
    if not path.is_file():
        return None
    try:
        data: Any = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return None
    if not isinstance(data, dict) or not isinstance(data.get("files"), dict):
        return None
    return data


def load_changed_lines(path: Path) -> dict[str, set[int]] | None:
    """Load a `changed_lines.json` artifact, or None when missing/malformed."""
    data = _load_artifact(path)
    if data is None:
        return None
    return _parse_line_map(data["files"])


def load_deleted_lines(path: Path) -> dict[str, set[int]] | None:
    """Load the `deleted` map of a `changed_lines.json` artifact.

    None when the artifact is missing or malformed. An artifact written before
    deleted lines were recorded has no `deleted` key and yields `{}`.
    """
    data = _load_artifact(path)
    if data is None:
        return None
    deleted = data.get("deleted")
    if not isinstance(deleted, dict):
        return {}
    return _parse_line_map(deleted)


def _parse_line_map(files: dict[Any, Any]) -> dict[str, set[int]]:
    changed: dict[str, set[int]] = {}
    for raw_path, raw_lines in files.items():
        if not isinstance(raw_path, str) or not isinstance(raw_lines, list):
            continue
        normalized = _normalize_repo_path(raw_path)
        if not normalized:
            continue
        lines: set[int] = set()
        for item in raw_lines:
            if isinstance(item, int) and not isinstance(item, bool) and item >= 1:
                lines.add(item)
        if lines:
            changed[normalized] = lines
    return changed


def line_range_intersects_changed_lines(
    file_path: str,
    start_line: int,
    end_line: int,
    changed_by_file: dict[str, set[int]],
) -> bool:
    """True when [start_line, end_line] overlaps at least one changed `+` line."""
    if start_line > end_line or start_line < 1:
        return False

    normalized = _normalize_repo_path(file_path)
    changed_lines = changed_by_file.get(normalized)
    if not changed_lines:
        return False

    return any(start_line <= line <= end_line for line in changed_lines)
