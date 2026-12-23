#!/usr/bin/env python3
r"""
collect_summaries.py — collect per-skill top-level `summary` strings for posting
                       as PR-level comments.

Reads every per-skill findings JSON written by `perform_reviews` under a
`--findings-dir`, extracts each non-empty top-level `summary` string together
with its `skill_id`, and writes them to `--summaries-out` as
`{"summaries": [{"skill_id": "<str>", "summary": "<str>"}]}`.

Summaries are top-level PR comments, not findings, and deliberately bypass the
findings quality-gate chain (merge diff-range filtering, dedup, grading, conflict
resolution). This stage reads the same per-skill files `merge_findings.py` reads
but only ever looks at the `summary` field, never the `findings` array, so the two
stages run in parallel off the same inputs without interfering. Files that carry
no non-empty `summary` (e.g. `codex_review.json`, finding-only skills) are skipped.

A JSON summary is printed to stdout so the orchestrator can surface counts:

    {"summary_count": N, "skipped_skill_files": S}

Usage:
    python3 collect_summaries.py --findings-dir <dir> --summaries-out <path>

Exit codes:
    0 — Success (including the "no per-skill files / no summaries" case where
        `--findings-dir` does not exist).
    1 — `--findings-dir` exists but is not a directory, or an I/O error.
    2 — Invalid CLI arguments (argparse default).

Per-skill input schema (produced by `perform_reviews`):

    {
      "skill_id": "<str>",
      "triggered_by": ["file:...", "content:..."],
      "files_read": ["<str>", "..."],
      "summary": "<optional markdown overview>",
      "findings": [ ... ]
    }

Output schema (`summaries.json`):

    {
      "summaries": [
        {"skill_id": "<str>", "summary": "<markdown>"}
      ]
    }
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _load_skill_payload(path: Path) -> dict[str, Any] | None:
    """Load a per-skill JSON file as a dict, tolerating unreadable/malformed files.

    Unlike `merge_findings._load_skill_payload`, this does not require a
    `findings` list: a summary-only skill (no findings, just a `summary`) is a
    valid input here.
    """
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.warning("Failed to read skill findings file: %s", path, exc_info=True)
        return None

    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        logger.warning("Skill findings file is not valid JSON: %s", path, exc_info=True)
        return None

    if not isinstance(payload, dict):
        logger.warning(
            "Skill findings file root is not an object: %s (type=%s)",
            path,
            type(payload).__name__,
        )
        return None

    return payload


def collect_summaries(findings_dir: Path) -> tuple[list[dict[str, str]], int]:
    """Collect every non-empty per-skill `summary` under `findings_dir`.

    Returns (summaries, skipped_skill_files). `summaries` is a list of
    `{"skill_id", "summary"}` dicts, one per per-skill file that carries a
    non-empty `summary` string. `skipped_skill_files` counts files that were
    unreadable or malformed. Files that parse cleanly but carry no non-empty
    `summary` are simply omitted (not counted as skipped), mirroring how
    `merge_findings` treats a file with an empty `findings` list.
    """
    summaries: list[dict[str, str]] = []
    skipped_skill_files = 0

    if not findings_dir.exists():
        logger.info(
            "Findings directory does not exist; treating as no summaries produced: %s",
            findings_dir,
        )
        return summaries, skipped_skill_files

    for skill_file in sorted(findings_dir.glob("*.json")):
        if not skill_file.is_file():
            continue

        payload = _load_skill_payload(skill_file)
        if payload is None:
            skipped_skill_files += 1
            continue

        summary = payload.get("summary")
        if not isinstance(summary, str) or not summary.strip():
            continue

        # Key the summary off the orchestrator-controlled findings filename stem
        # (the sanitized skill id `perform_reviews` writes), never the
        # model-authored `skill_id` in the payload. The stem is what
        # render_summaries_block renders as the attribution line (and resolves
        # product_area from), so a stale or copied payload `skill_id` can't
        # hijack another skill's attribution — mirroring how merge_findings
        # enforces scope off the trusted filename.
        summaries.append({"skill_id": skill_file.stem, "summary": summary})

    return summaries, skipped_skill_files


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--findings-dir", required=True, type=Path)
    parser.add_argument("--summaries-out", required=True, type=Path)
    args = parser.parse_args(argv)

    if args.findings_dir.exists() and not args.findings_dir.is_dir():
        logger.error("--findings-dir is not a directory: %s", args.findings_dir)
        return 1

    try:
        summaries, skipped = collect_summaries(args.findings_dir)
    except OSError:
        logger.exception("Unrecoverable I/O error during summary collection")
        return 1

    try:
        _write_json(args.summaries_out, {"summaries": summaries})
    except OSError:
        logger.exception("Failed to write output file")
        return 1

    print(
        json.dumps(
            {
                "summary_count": len(summaries),
                "skipped_skill_files": skipped,
            }
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
