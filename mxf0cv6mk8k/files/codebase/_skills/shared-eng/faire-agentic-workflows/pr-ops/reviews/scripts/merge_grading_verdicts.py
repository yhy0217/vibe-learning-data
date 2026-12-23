#!/usr/bin/env python3
"""
merge_grading_verdicts.py — Stage 5b: assemble graded findings from per-finding verdicts.

Reads:
  --surviving-findings   `dedup/surviving_findings.json` (the list the grader
                         was asked to evaluate, indexed by position).
  --filtered-findings    `dedup/filtered_findings.json` (already contains
                         `filtered_threshold` then `filtered_dedup` entries —
                         carried forward verbatim).
  --verdicts-dir         Directory containing per-finding verdict JSON files
                         written by the `grade_finding` sub-agents. Filenames
                         are not enforced; the `idx` field inside each verdict
                         determines which dedup-surviving finding it applies to.

Writes:
  --surviving-out        `grading/surviving_findings.json` — the dedup-surviving
                         findings the grader accepted, with `grading_outcome:
                         "accepted_grader"` and `grader_reason` attached for
                         offline calibration.
  --filtered-out         `grading/filtered_findings.json` — the entire dedup
                         filtered-list carried forward unchanged, then the
                         grader-rejected findings appended last with
                         `grading_outcome: "filtered_grader"` and `grader_reason`.

Final filtered ordering is `filtered_threshold` → `filtered_dedup` →
`filtered_grader`, which matches the cumulative carry-forward pattern the
threshold and dedup stages already use.

Verdict schema (LLM-emitted):

    {"idx": <int>, "accept": true,  "grader_reason": "<≤200 chars>"}
    {"idx": <int>, "accept": false, "grader_reason": "<≤200 chars>"}

Both accept and reject carry rationale (symmetric verdicts) so offline
evaluation can audit not just *which* findings were filtered but *why* the
grader accepted the survivors — critical during the launch period when the
rubric is still being calibrated.

Failure modes (all per-finding, all fail-open accept):
  - Malformed verdict file (unreadable, bad JSON, non-object root, missing
    `accept`, missing `idx`, missing/empty `grader_reason`, etc.) → counted
    under `skipped_verdicts`.
  - Verdict referencing an `idx` that is not in the dedup-surviving list →
    ignored with a WARNING; counted under `skipped_verdicts`.
  - Multiple verdicts for the same `idx` → the last one wins (lexicographic
    filename order); a WARNING is logged.
  - Surviving findings with no matching verdict → counted under
    `missing_verdicts`.

There is intentionally no in-process "the grader is fully broken" guard.
Conditions like "every finding fail-opened" are observable via the metrics
below; alarming on them is the monitoring layer's job, not this script's.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"surviving_count": N, "grader_filtered_count": M,
     "total_filtered_count": T, "skipped_verdicts": K, "missing_verdicts": Q}

Exit codes:
    0 — Success (including all per-finding fail-open paths above).
    1 — Unrecoverable IO error, or malformed required input
        (`dedup/surviving_findings.json` / `dedup/filtered_findings.json`
        missing/invalid).
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

from finding_text import compose_description, has_structured_text

logger = logging.getLogger(__name__)

FILTERED_GRADER_OUTCOME = "filtered_grader"
ACCEPTED_GRADER_OUTCOME = "accepted_grader"
FAIL_OPEN_REASON = "no usable verdict — failed open to accept"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_payload(path: Path) -> dict[str, Any]:
    """Read a required dedup payload file. Raises ValueError on any failure."""
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError as err:
        raise ValueError(f"Failed to read payload file: {path}") from err

    try:
        payload = json.loads(raw)
    except json.JSONDecodeError as err:
        raise ValueError(f"Payload file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Payload file root must be a JSON object: {path}")

    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(
            f"Payload file must contain a `findings` array: {path} "
            f"(got type={type(findings).__name__})"
        )
    return payload


def _read_findings(path: Path) -> list[dict[str, Any]]:
    """Read a required dedup payload and return its `findings` array.

    Non-object entries are dropped with a WARNING. Positions are kept stable by
    *replacing* dropped entries with `{}` rather than removing them, so
    `idx`-based lookups stay simple without leaking bogus data downstream.
    """
    payload = _read_payload(path)
    raw_list = payload["findings"]
    cleaned: list[dict[str, Any]] = []
    for i, entry in enumerate(raw_list):
        if isinstance(entry, dict):
            cleaned.append(entry)
        else:
            logger.warning(
                "Finding at index %d in %s is not a JSON object; "
                "treating as missing",
                i,
                path,
            )
            cleaned.append({})
    return cleaned


class Verdict:
    """A single grader verdict against one dedup-surviving finding by `idx`."""

    __slots__ = ("idx", "accept", "grader_reason")

    def __init__(
        self,
        idx: int,
        accept: bool,
        grader_reason: str,
    ) -> None:
        self.idx = idx
        self.accept = accept
        self.grader_reason = grader_reason


def _parse_verdict_file(path: Path) -> Verdict | None:
    """Parse one verdict JSON. Returns None on any structural error.

    The contract is strict and symmetric: `accept` MUST be a real `bool`,
    `idx` a real `int`, and `grader_reason` a non-empty string regardless of
    whether the verdict accepts or rejects. The accept rationale is what
    makes offline calibration possible — without it we could not tell whether
    a finding survived because the grader verified it, or because the grader
    pattern-matched the description and rubber-stamped.
    """
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.warning("Failed to read verdict file: %s", path, exc_info=True)
        return None

    try:
        data = json.loads(raw)
    except json.JSONDecodeError:
        logger.warning(
            "Verdict file is not valid JSON: %s",
            path,
            exc_info=True,
        )
        return None

    if not isinstance(data, dict):
        logger.warning(
            "Verdict file root is not an object: %s (type=%s)",
            path,
            type(data).__name__,
        )
        return None

    idx_raw = data.get("idx")
    if not isinstance(idx_raw, int) or isinstance(idx_raw, bool):
        logger.warning(
            "Verdict file has missing or non-integer `idx`: %s (raw=%r)",
            path,
            idx_raw,
        )
        return None

    accept_raw = data.get("accept")
    if not isinstance(accept_raw, bool):
        logger.warning(
            "Verdict file has missing or non-boolean `accept`: %s (raw=%r)",
            path,
            accept_raw,
        )
        return None

    reason_raw = data.get("grader_reason")
    if not isinstance(reason_raw, str) or not reason_raw.strip():
        logger.warning(
            "Verdict missing non-empty `grader_reason`: %s (raw=%r) — "
            "rationale is required on both accept and reject",
            path,
            reason_raw,
        )
        return None

    return Verdict(
        idx=idx_raw,
        accept=accept_raw,
        grader_reason=reason_raw.strip(),
    )


def load_verdicts(
    verdicts_dir: Path, num_findings: int
) -> tuple[dict[int, Verdict], int]:
    """Walk `verdicts_dir/*.json` and return (verdicts_by_idx, skipped_count).

    Behavior:
      - Missing directory → empty dict, 0 skipped (the upstream `for:` may
        have legitimately produced no verdicts, e.g. zero surviving findings).
      - Files traversed in lexicographic filename order so duplicate-`idx`
        resolution is deterministic ("last one wins").
      - Verdicts whose `idx` is out of range are skipped (counted).
    """
    verdicts_by_idx: dict[int, Verdict] = {}
    skipped = 0

    if not verdicts_dir.exists():
        logger.info(
            "Verdicts directory does not exist; treating all findings as "
            "ungraded (fail-open accept): %s",
            verdicts_dir,
        )
        return verdicts_by_idx, skipped

    if not verdicts_dir.is_dir():
        logger.warning(
            "Verdicts path exists but is not a directory: %s (treating as empty)",
            verdicts_dir,
        )
        return verdicts_by_idx, skipped

    for verdict_file in sorted(verdicts_dir.glob("*.json")):
        if not verdict_file.is_file():
            continue
        verdict = _parse_verdict_file(verdict_file)
        if verdict is None:
            skipped += 1
            continue
        if verdict.idx < 0 or verdict.idx >= num_findings:
            logger.warning(
                "Verdict %s references unknown idx=%d (only %d surviving "
                "findings); skipping",
                verdict_file,
                verdict.idx,
                num_findings,
            )
            skipped += 1
            continue
        if verdict.idx in verdicts_by_idx:
            logger.warning(
                "Multiple verdicts for idx=%d; %s overrides earlier verdict",
                verdict.idx,
                verdict_file,
            )
        verdicts_by_idx[verdict.idx] = verdict

    return verdicts_by_idx, skipped


def merge(
    surviving_findings: list[dict[str, Any]],
    dedup_filtered_findings: list[dict[str, Any]],
    verdicts_by_idx: dict[int, Verdict],
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], int]:
    """Apply per-finding verdicts to the dedup-surviving list.

    Returns:
      grading_surviving — accepted findings, each annotated with
                          `grading_outcome: "accepted_grader"` and
                          `grader_reason`. Findings that fail open carry
                          `grader_reason = FAIL_OPEN_REASON`.
      grading_filtered  — dedup-filtered carry-forward (verbatim) followed by
                          grader-rejected findings annotated with
                          `grading_outcome: "filtered_grader"` and
                          `grader_reason`.
      missing_verdicts  — count of non-empty surviving findings that ended up
                          without a usable verdict (the fail-open rate, the
                          signal a downstream alarm should watch). Includes
                          both "no file written" and "file present but
                          unusable" cases — the latter overlaps with
                          `skipped_verdicts`, which separately measures
                          grader-output quality at the file level. Empty
                          surviving entries are excluded since the grader was
                          never asked about them.
    """
    grading_surviving: list[dict[str, Any]] = []
    grader_rejections: list[dict[str, Any]] = []
    missing_verdicts = 0

    for idx, finding in enumerate(surviving_findings):
        if not finding:
            logger.warning(
                "Surviving finding at idx=%d is empty/missing; treating as "
                "accepted (fail-open) but the entry is unusable downstream",
                idx,
            )
            grading_surviving.append(finding)
            continue

        verdict = verdicts_by_idx.get(idx)
        if verdict is None:
            logger.warning(
                "No verdict for surviving finding idx=%d (%s); failing "
                "open to accept",
                idx,
                finding.get("file_path", "<unknown>"),
            )
            accepted = dict(finding)
            accepted["grading_outcome"] = ACCEPTED_GRADER_OUTCOME
            accepted["grader_reason"] = FAIL_OPEN_REASON
            grading_surviving.append(accepted)
            missing_verdicts += 1
            continue

        if verdict.accept:
            accepted = dict(finding)
            accepted["grading_outcome"] = ACCEPTED_GRADER_OUTCOME
            accepted["grader_reason"] = verdict.grader_reason
            grading_surviving.append(accepted)
        else:
            rejected = dict(finding)
            rejected["grading_outcome"] = FILTERED_GRADER_OUTCOME
            rejected["grader_reason"] = verdict.grader_reason
            grader_rejections.append(rejected)

    grading_filtered = list(dedup_filtered_findings) + grader_rejections
    return grading_surviving, grading_filtered, missing_verdicts


def _sync_description(finding: dict[str, Any]) -> dict[str, Any]:
    # `description` still holds the text merge_findings built before dedup edited
    # the three fields. Rebuild it so ReviewBench and the evaluator, which read
    # only `description`, see the same text that gets posted.
    if not has_structured_text(finding):
        return finding
    return {**finding, "description": compose_description(finding)}


def _write_payload(path: Path, findings: list[dict[str, Any]]) -> None:
    findings = [_sync_description(finding) for finding in findings]
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n",
        encoding="utf-8",
    )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to dedup/surviving_findings.json (the list the grader evaluated).",
    )
    parser.add_argument(
        "--filtered-findings",
        required=True,
        type=Path,
        help="Path to dedup/filtered_findings.json (carried forward unchanged).",
    )
    parser.add_argument(
        "--verdicts-dir",
        required=True,
        type=Path,
        help="Directory containing per-finding verdict JSON files written by "
        "`grade_finding` sub-agents.",
    )
    parser.add_argument(
        "--surviving-out",
        required=True,
        type=Path,
        help="Output path for grading/surviving_findings.json (accepted findings).",
    )
    parser.add_argument(
        "--filtered-out",
        required=True,
        type=Path,
        help="Output path for grading/filtered_findings.json (cumulative "
        "filtered list).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        surviving = _read_findings(args.surviving_findings)
        dedup_filtered = _read_findings(args.filtered_findings)
    except ValueError as err:
        logger.error("%s", err)
        return 1

    verdicts_by_idx, skipped_verdicts = load_verdicts(args.verdicts_dir, len(surviving))

    grading_surviving, grading_filtered, missing_verdicts = merge(
        surviving_findings=surviving,
        dedup_filtered_findings=dedup_filtered,
        verdicts_by_idx=verdicts_by_idx,
    )

    try:
        _write_payload(args.surviving_out, grading_surviving)
        _write_payload(args.filtered_out, grading_filtered)
    except OSError:
        logger.exception("Fatal I/O error while writing grading artifacts")
        return 1

    grader_filtered_count = len(grading_filtered) - len(dedup_filtered)
    summary = {
        "surviving_count": len(grading_surviving),
        "grader_filtered_count": grader_filtered_count,
        "total_filtered_count": len(grading_filtered),
        "skipped_verdicts": skipped_verdicts,
        "missing_verdicts": missing_verdicts,
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
