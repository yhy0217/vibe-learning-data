#!/usr/bin/env python3
"""pass_through_empty_findings.py — Stand-in for an LLM filter stage with no input.

`apply_dedup_filter` and `resolve_conflicts` are LLM ops with a fixed start-up
cost (~11.6 s and ~7.8 s median, CREV-522), but when their surviving input is
empty there is nothing to compare. The orchestrator then runs this script in
their place (mutually exclusive via `when:`). It writes the same two output
files the LLM stage would write, so every downstream reader is unchanged:

  --stage dedup     (replaces `apply_dedup_filter` when `merge_findings`
                    produced 0 findings)
                    - `dedup/surviving_findings.json` = `{"findings": []}`
                    - `dedup/filtered_findings.json` = every entry of
                      `graded/filtered_findings.json`, in order, with
                      `grading_outcome: "filtered_threshold"` set. That is the
                      bucket the dedup prompt gives carried-forward drops;
                      `merge_findings` writes them with only a debug
                      `filter_reason`, and telemetry would record a missing
                      outcome as `filtered_unknown`.

  --stage conflict  (replaces `resolve_conflicts` when `merge_grading_verdicts`
                    accepted 0 findings) — exactly the prompt's "Empty-input
                    short-circuit":
                    - `conflict/surviving_findings.json` = `{"findings": []}`
                    - `conflict/filtered_findings.json` = verbatim copy of
                      `grading/filtered_findings.json`

The surviving input is re-read and must be empty, so a `when:`
misconfiguration fails loudly instead of silently dropping findings.

A JSON summary with the replaced op's output names is printed to stdout:

    dedup:    {"surviving_count": 0, "dedup_filtered_count": 0,
               "total_filtered_count": N}
    conflict: {"surviving_count": 0, "skill_contravention_filtered_count": 0,
               "conflict_suppressed_count": 0, "total_filtered_count": N,
               "malformed_output": false}

Exit codes:
    0 — Success.
    1 — Missing/malformed input file, or the surviving input is not empty.
    2 — Invalid CLI arguments.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

FILTERED_THRESHOLD_OUTCOME = "filtered_threshold"
STAGES = ("dedup", "conflict")


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def read_findings(path: Path) -> tuple[str, list[dict[str, Any]]]:
    """Return the file's raw text and its validated `findings` list."""
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as err:
        raise ValueError(f"Failed to read findings file: {path}") from err
    try:
        payload = json.loads(text)
    except json.JSONDecodeError as err:
        raise ValueError(f"Findings file is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"Findings file root must be a JSON object: {path}")
    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"Findings file must contain a `findings` list: {path}")
    for index, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"`findings[{index}]` must be a JSON object: {path}")
    return text, findings


def carry_forward_threshold_drops(
    filtered: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """`graded/filtered_findings.json` entries as the dedup stage carries them.

    Shared with `apply_filter_decisions.py`, which writes the same file when
    the dedup stage has findings to compare.
    """
    return [
        {**finding, "grading_outcome": FILTERED_THRESHOLD_OUTCOME}
        for finding in filtered
    ]


def write_text(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def write_findings(path: Path, findings: list[dict[str, Any]]) -> None:
    write_text(path, json.dumps({"findings": findings}, indent=2) + "\n")


def run(
    *,
    stage: str,
    surviving_findings: Path,
    filtered_findings: Path,
    surviving_out: Path,
    filtered_out: Path,
) -> dict[str, Any]:
    if stage not in STAGES:
        raise ValueError(f"stage must be one of {STAGES}, got {stage!r}")
    _, surviving = read_findings(surviving_findings)
    if surviving:
        raise ValueError(
            f"{stage} pass-through requires 0 surviving findings, got "
            f"{len(surviving)} in {surviving_findings}"
        )
    filtered_text, filtered = read_findings(filtered_findings)

    write_findings(surviving_out, [])
    if stage == "dedup":
        write_findings(filtered_out, carry_forward_threshold_drops(filtered))
        return {
            "surviving_count": 0,
            "dedup_filtered_count": 0,
            "total_filtered_count": len(filtered),
        }

    write_text(filtered_out, filtered_text)
    return {
        "surviving_count": 0,
        "skill_contravention_filtered_count": 0,
        "conflict_suppressed_count": 0,
        "total_filtered_count": len(filtered),
        "malformed_output": False,
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", required=True, choices=STAGES)
    parser.add_argument("--surviving-findings", required=True, type=Path)
    parser.add_argument("--filtered-findings", required=True, type=Path)
    parser.add_argument("--surviving-out", required=True, type=Path)
    parser.add_argument("--filtered-out", required=True, type=Path)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        result = run(
            stage=args.stage,
            surviving_findings=args.surviving_findings,
            filtered_findings=args.filtered_findings,
            surviving_out=args.surviving_out,
            filtered_out=args.filtered_out,
        )
    except (ValueError, OSError):
        logger.exception("failed to write %s pass-through findings", args.stage)
        return 1
    json.dump(result, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
