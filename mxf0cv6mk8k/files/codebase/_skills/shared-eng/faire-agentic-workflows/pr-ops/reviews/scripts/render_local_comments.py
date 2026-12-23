#!/usr/bin/env python3
"""
render_local_comments.py — deterministic local output for review findings.

Reads the final surviving and filtered finding artifacts and writes a
human-readable local review report to `--report-out`. The report is plain text
so the person (or agent) running the orchestrator can immediately see which
comments survived and where to inspect findings that were filtered out.

A JSON summary is printed to stdout (so the orchestrator can surface counts and
the report path via its `outputs:` block):

    {"report_path": "<path>", "surviving_count": N, "filtered_count": M}
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from collections import defaultdict
from pathlib import Path
from typing import TypedDict, cast

from finding_text import compose_description
from finding_types import is_low_confidence
from summaries_artifact import read_summaries

logger = logging.getLogger(__name__)

# Mirrors merge_grading_verdicts.FAIL_OPEN_REASON. Duplicated rather than
# imported so this script stays free of cross-stage Python dependencies.
FAIL_OPEN_REASON = "no usable verdict — failed open to accept"

OUTCOME_LABELS: list[tuple[str, str]] = [
    ("filtered_threshold", "threshold"),
    ("filtered_dedup", "dedup"),
    ("filtered_grader", "grader"),
    ("filtered_skill_contravention", "skill"),
    ("conflict_suppressed", "conflict"),
]

# Local-mode rendering shows an 8-char prefix of each Finding's UUID so a
# developer running the pipeline can grep into the run's trace artifacts
# without copying the full UUID. The prefix is a render-time projection of
# the full `id` field stored on the Finding — never a persisted field of its
# own. See the Code Review Canonical Finding ID PRD for the rationale.
ID_PREFIX_HEX_CHARS = 8
MISSING_ID_PLACEHOLDER = "?"


class Finding(TypedDict, total=False):
    id: str
    file_path: str
    line_range: list[int]
    side: str
    description: str
    problem_summary: str
    problem_details: str
    action: str
    confidence: float
    debug_reason: str
    grading_outcome: str
    grader_reason: str


class Summary(TypedDict, total=False):
    skill_id: str
    summary: str


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_findings(path: Path) -> list[Finding]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read findings file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Findings file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Findings file root must be a JSON object: {path}")

    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"Findings file must contain a `findings` array: {path}")

    normalized: list[Finding] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"Finding at index {idx} must be a JSON object: {path}")
        normalized.append(cast(Finding, finding))
    return normalized


def _read_summaries(path: Path) -> list[Summary]:
    # Structural parse is shared; local rendering is best-effort and applies no
    # per-entry field validation of its own.
    return [cast(Summary, entry) for entry in read_summaries(path)]


def _line_range(finding: Finding) -> tuple[int, int]:
    raw = finding.get("line_range")
    if (
        isinstance(raw, list)
        and len(raw) == 2
        and isinstance(raw[0], int)
        and isinstance(raw[1], int)
    ):
        return raw[0], raw[1]
    return 0, 0


def _line_label(finding: Finding) -> str:
    start, end = _line_range(finding)
    if start <= 0:
        return "Line unknown"
    label = f"Line {start}" if start == end else f"Line {start}-{end}"
    side = finding.get("side")
    if isinstance(side, str) and side.strip().upper() == "LEFT":
        # Pre-image numbers: the lines exist only before the change.
        return f"Deleted {label.lower()}"
    return label


def _id_prefix_tag(finding: Finding) -> str:
    """Return the `[id: <8-char prefix>]` tag for a Finding.

    The 8 chars are the leading hex of the UUID with hyphens stripped — long
    enough to be greppable into the run's trace artifacts at the scale of one
    run, short enough to keep the human-eye report readable. The full UUID is
    what's stored on the Finding; this is purely a render-stage projection.

    Defense-in-depth: per-stage schemas guarantee `id` is present, but render
    is the last surface a developer sees, so a missing or malformed `id`
    renders as `[id: ?]` rather than crashing the report. A future
    GitHub-posting stage will be the strict enforcer of `id` presence.
    """
    raw = finding.get("id")
    if not isinstance(raw, str) or not raw:
        return f"[id: {MISSING_ID_PLACEHOLDER}]"
    hex_only = raw.replace("-", "")
    prefix = hex_only[:ID_PREFIX_HEX_CHARS]
    if not prefix:
        return f"[id: {MISSING_ID_PLACEHOLDER}]"
    return f"[id: {prefix}]"


def _finding_sort_key(finding: Finding) -> tuple[str, int, int, str]:
    start, end = _line_range(finding)
    return (
        str(finding.get("file_path", "")),
        start,
        end,
        str(finding.get("description", "")),
    )


def _filter_breakdown(filtered_findings: list[Finding]) -> str | None:
    """Return a parenthetical breakdown like "(1 threshold, 1 dedup, 2 grader)",
    or None when no findings carry a recognized `grading_outcome`."""
    counts: dict[str, int] = defaultdict(int)
    for finding in filtered_findings:
        outcome = finding.get("grading_outcome")
        if isinstance(outcome, str):
            counts[outcome] += 1

    parts = [
        f"{counts[outcome]} {label}"
        for outcome, label in OUTCOME_LABELS
        if counts.get(outcome, 0) > 0
    ]
    if not parts:
        return None
    return "(" + ", ".join(parts) + ")"


def _count_failed_open(surviving_findings: list[Finding]) -> int:
    """Count surviving findings that the grader could not produce a usable
    verdict for — they fail open to accepted, and the human reading the report
    should know they were not actually graded."""
    return sum(
        1
        for finding in surviving_findings
        if finding.get("grading_outcome") == "accepted_grader"
        and finding.get("grader_reason") == FAIL_OPEN_REASON
    )


def _append_summaries(lines: list[str], summaries: list[Summary]) -> None:
    """Append a top-level summaries section to the report, if any exist.

    Summaries are not findings and are not quality-gated; they are surfaced here
    purely for local/eval visibility into what would be posted as PR-level
    comments.
    """
    if not summaries:
        return
    lines.append("")
    lines.append(
        f"{len(summaries)} top-level summary comment(s) "
        "(not subject to quality gates):"
    )
    for entry in summaries:
        skill_id = entry.get("skill_id")
        summary = entry.get("summary")
        skill_label = (
            skill_id if isinstance(skill_id, str) and skill_id else "<unknown skill>"
        )
        text = summary if isinstance(summary, str) and summary else "<empty summary>"
        lines.append(f"[{skill_label}] {text}")


def _render_findings(
    surviving_findings: list[Finding],
    filtered_findings: list[Finding],
    filtered_findings_path: Path,
    summaries: list[Summary] | None = None,
) -> str:
    summaries = summaries or []
    filtered_count = len(filtered_findings)
    breakdown = _filter_breakdown(filtered_findings)
    breakdown_suffix = f" {breakdown}" if breakdown else ""

    lines = [
        f"{len(surviving_findings)} finding(s) survived review filtering.",
        f"{filtered_count} finding(s) were filtered out before rendering"
        f"{breakdown_suffix}. See {filtered_findings_path} for details.",
    ]

    failed_open = _count_failed_open(surviving_findings)
    if failed_open > 0:
        plural = "s" if failed_open != 1 else ""
        verb = "were" if failed_open != 1 else "was"
        lines.append(
            f"Note: {failed_open} grader verdict{plural} {verb} unparseable or "
            f"missing; that finding appears unfiltered above."
        )

    lines.append("")

    if not surviving_findings:
        lines.append("NO_COMMENTS")
        _append_summaries(lines, summaries)
        return "\n".join(lines)

    findings_by_file: dict[str, list[Finding]] = defaultdict(list)
    for finding in sorted(surviving_findings, key=_finding_sort_key):
        file_path = finding.get("file_path")
        if isinstance(file_path, str) and file_path:
            findings_by_file[file_path].append(finding)
        else:
            findings_by_file["<unknown file>"].append(finding)

    first_file = True
    for file_path in sorted(findings_by_file):
        if not first_file:
            lines.append("")
        first_file = False

        lines.append(file_path)
        for finding in findings_by_file[file_path]:
            description = compose_description(finding)
            if not description:
                description = "<missing description>"
            label = _line_label(finding)
            if is_low_confidence(finding.get("confidence")):
                label += " (low confidence)"
            lines.append(f"{label}: {description} {_id_prefix_tag(finding)}")

            annotations = finding.get("conflict_annotations")
            if isinstance(annotations, list):
                for annotation in annotations:
                    if not isinstance(annotation, dict):
                        continue
                    skill_id = annotation.get("skill_id")
                    summary = annotation.get("summary")
                    if isinstance(skill_id, str) and isinstance(summary, str):
                        lines.append(f"Conflicting view ({skill_id}): {summary}")

            debug_reason = finding.get("debug_reason")
            if isinstance(debug_reason, str) and debug_reason:
                lines.append(f"Debug reason: {debug_reason}")

    _append_summaries(lines, summaries)
    return "\n".join(lines)


def render_local_comments(
    surviving_findings_path: Path,
    filtered_findings_path: Path,
    summaries_path: Path | None = None,
) -> str:
    surviving_findings = _read_findings(surviving_findings_path)
    filtered_findings = _read_findings(filtered_findings_path)
    summaries = _read_summaries(summaries_path) if summaries_path is not None else []
    return _render_findings(
        surviving_findings=surviving_findings,
        filtered_findings=filtered_findings,
        filtered_findings_path=filtered_findings_path,
        summaries=summaries,
    )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to the final surviving_findings.json artifact.",
    )
    parser.add_argument(
        "--filtered-findings",
        required=True,
        type=Path,
        help="Path to the final filtered_findings.json artifact.",
    )
    parser.add_argument(
        "--report-out",
        required=True,
        type=Path,
        help="Path to write the rendered human-readable report to.",
    )
    parser.add_argument(
        "--summaries",
        required=False,
        type=Path,
        default=None,
        help="Optional path to summaries/summaries.json (top-level summary "
        "comments). When present, a summaries section is appended to the report.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        surviving_findings = _read_findings(args.surviving_findings)
        filtered_findings = _read_findings(args.filtered_findings)
    except ValueError as err:
        logger.error("Failed to read findings: %s", err)
        return 1

    summaries: list[Summary] = []
    if args.summaries is not None:
        if args.summaries.is_file():
            try:
                summaries = _read_summaries(args.summaries)
            except ValueError as err:
                # Summaries are an optional, non-gated extra; never fail the
                # local report just because they could not be read.
                logger.warning(
                    "Failed to read summaries; rendering without them: %s", err
                )
        else:
            logger.info(
                "Summaries file not found; rendering without summaries: %s",
                args.summaries,
            )

    rendered = _render_findings(
        surviving_findings=surviving_findings,
        filtered_findings=filtered_findings,
        filtered_findings_path=args.filtered_findings,
        summaries=summaries,
    )

    args.report_out.parent.mkdir(parents=True, exist_ok=True)
    args.report_out.write_text(rendered + "\n", encoding="utf-8")

    summary = {
        "report_path": str(args.report_out),
        "surviving_count": len(surviving_findings),
        "filtered_count": len(filtered_findings),
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
