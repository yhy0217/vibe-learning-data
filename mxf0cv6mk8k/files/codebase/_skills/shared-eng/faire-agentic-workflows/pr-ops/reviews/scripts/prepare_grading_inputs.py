#!/usr/bin/env python3
"""
prepare_grading_inputs.py — Stage 5a: prepare per-finding grading inputs.

Reads the dedup-surviving findings JSON produced by `apply_dedup_filter` and
emits a flat array of self-contained per-finding entries that the
`grade_finding` orchestrator step iterates over.

Each entry is annotated with a stable `idx` (the input-array index) so the
grading sub-agent can write its verdict to a deterministic per-finding path
(`grading/verdicts/<idx>.json`) and `merge_grading_verdicts.py` can join the
verdicts back to their originating findings without relying on LLM output to
echo a key.

`skill_id` is intentionally NOT included on per-finding grading entries: the
grader is meant to evaluate findings on their own merits (does the cited code
actually exhibit the described problem? does the description name a concrete
change?) and exposing the originating skill invites the grader to defer to
"this came from a real rule" reasoning. The dedup-surviving payload still
carries `skill_id`, so the merge step preserves it on the final output;
only the per-finding grading-input view drops it.

A JSON object is printed to stdout (so the orchestrator can surface the
array via its `outputs:` block):

    {"findings_to_grade": [ ... ]}

Per-entry shape:

    {
      "idx": <int>,                      # 0-based stable index
      "file_path": "<str>",
      "line_start": <int>,
      "line_end": <int>,
      "line_range": [<start>, <end>],    # preserved for structural use
      "description": "<str>",            # composed from problem_summary /
                                         # problem_details / action when present
      "confidence": <float>,
      "severity": <float>,
      "debug_reason": "<str>" | absent   # only when present on input
      "side": "LEFT" | absent            # lines are deleted, pre-image numbers
      "head_snapshot_path": "<str>" | absent
    }

`side: "LEFT"` marks a finding about deleted code: its lines are numbered in
the file as it was before the PR, so the grader reads the pre-PR copy.
`head_snapshot_path` is never set for such a finding.

`head_snapshot_path` is `<snapshot-dir>/<file_path>.head` when `--snapshot-dir`
holds that PR-head copy written by `restore_trusted_skills.py`. The security
reset puts skill files back at their base version, so the grader reads that
copy instead of the working tree.

Usage:
    python3 prepare_grading_inputs.py --surviving-findings <path> \
        [--snapshot-dir <guidance-head>]

Exit codes:
    0 — Success (JSON printed to stdout). Includes the "missing or empty
        input" case where `findings_to_grade` is `[]`.
    1 — Unrecoverable error (e.g. malformed JSON root, IO error).
    2 — Invalid CLI arguments (argparse default).

The contract is intentionally fail-open on a missing input file: when the
upstream dedup stage produces no surviving findings, downstream `for:`
iteration must still cleanly run zero sub-agents rather than abort.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

from diff_changed_lines import LEFT_SIDE, finding_side
from finding_text import compose_description
from repo_paths import normalize_diff_path, normalize_path

logger = logging.getLogger(__name__)

_SNAPSHOT_SUFFIX = ".head"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _load_surviving_payload(path: Path) -> dict[str, Any] | None:
    """Load the dedup-surviving findings file.

    Returns:
        The parsed payload dict, or `None` when the file is missing
        (treated as "no findings produced" rather than an error).

    Raises:
        ValueError: when the file exists but is unreadable, malformed JSON,
            or has a non-object root.
    """
    if not path.exists():
        logger.info(
            "Surviving findings file does not exist; treating as no findings: %s",
            path,
        )
        return None

    try:
        raw = path.read_text(encoding="utf-8")
    except OSError as err:
        raise ValueError(f"Failed to read surviving findings file: {path}") from err

    try:
        payload = json.loads(raw)
    except json.JSONDecodeError as err:
        raise ValueError(f"Surviving findings file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Surviving findings file root must be a JSON object: {path}")

    return payload


def _line_range(finding: dict[str, Any]) -> tuple[int, int] | None:
    """Extract a `[start, end]` line range from a finding.

    Returns `None` for structurally malformed ranges (missing, wrong type,
    wrong arity, or boolean elements) so the caller can skip the finding —
    the grader cannot verify groundedness without a code anchor. `bool` is
    a subclass of `int` in Python, so the explicit bool exclusion keeps a
    JSON `[true, false]` from satisfying the int check.
    """
    raw = finding.get("line_range")
    if (
        isinstance(raw, list)
        and len(raw) == 2
        and isinstance(raw[0], int)
        and isinstance(raw[1], int)
        and not isinstance(raw[0], bool)
        and not isinstance(raw[1], bool)
    ):
        return raw[0], raw[1]
    return None


def head_snapshot_path(snapshot_dir: Path | None, file_path: str) -> str | None:
    """Return the PR-head `.head` copy of `file_path` under `snapshot_dir`, if any."""
    if snapshot_dir is None or not snapshot_dir.is_dir():
        return None
    root = snapshot_dir.resolve()
    for rel in dict.fromkeys(
        (normalize_path(file_path), normalize_diff_path(file_path))
    ):
        parts = rel.split("/")
        if rel.startswith("/") or any(part in ("", ".", "..") for part in parts):
            continue
        candidate = snapshot_dir / (rel + _SNAPSHOT_SUFFIX)
        resolved = candidate.resolve()
        if resolved.is_relative_to(root) and resolved.is_file():
            return candidate.as_posix()
    return None


def build_findings_to_grade(
    payload: dict[str, Any] | None, snapshot_dir: Path | None = None
) -> list[dict[str, Any]]:
    """Build the per-finding grading-input array from a dedup-surviving payload.

    Returns an empty list when `payload` is `None` (missing input file) or has
    no `findings` array. Findings with malformed `line_range`, `file_path`, or
    `description` are logged at WARNING and skipped — the grader cannot
    meaningfully verify groundedness without a code anchor.
    """
    if payload is None:
        return []

    findings = payload.get("findings")
    if not isinstance(findings, list):
        logger.warning(
            "Surviving payload missing `findings` list (got type=%s); "
            "treating as empty",
            type(findings).__name__,
        )
        return []

    entries: list[dict[str, Any]] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            logger.warning(
                "Finding at index %d is not a JSON object; skipping",
                idx,
            )
            continue

        line_range = _line_range(finding)
        if line_range is None:
            logger.warning(
                "Finding at index %d has missing or invalid line_range "
                "(raw=%r); skipping — grader cannot verify groundedness "
                "without a code anchor",
                idx,
                finding.get("line_range"),
            )
            continue

        file_path = finding.get("file_path")
        if not isinstance(file_path, str) or not file_path:
            logger.warning(
                "Finding at index %d has missing or invalid file_path; skipping",
                idx,
            )
            continue

        description = compose_description(finding)
        if not description:
            logger.warning(
                "Finding at index %d has no problem_summary or description; skipping",
                idx,
            )
            continue

        entry: dict[str, Any] = {
            "idx": idx,
            "file_path": file_path,
            "line_start": line_range[0],
            "line_end": line_range[1],
            "line_range": [line_range[0], line_range[1]],
            "description": description,
            "confidence": finding.get("confidence"),
            "severity": finding.get("severity"),
        }

        debug_reason = finding.get("debug_reason")
        if isinstance(debug_reason, str) and debug_reason:
            entry["debug_reason"] = debug_reason

        if finding_side(finding) == LEFT_SIDE:
            entry["side"] = LEFT_SIDE
        else:
            snapshot = head_snapshot_path(snapshot_dir, file_path)
            if snapshot is not None:
                entry["head_snapshot_path"] = snapshot

        entries.append(entry)

    return entries


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to dedup/surviving_findings.json (or any superset matching "
        "its schema).",
    )
    parser.add_argument(
        "--snapshot-dir",
        type=Path,
        default=None,
        help="restore_trusted_skills PR-head snapshot directory (optional).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        payload = _load_surviving_payload(args.surviving_findings)
    except ValueError as err:
        logger.error("%s", err)
        return 1

    entries = build_findings_to_grade(payload, args.snapshot_dir)

    json.dump({"findings_to_grade": entries}, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
