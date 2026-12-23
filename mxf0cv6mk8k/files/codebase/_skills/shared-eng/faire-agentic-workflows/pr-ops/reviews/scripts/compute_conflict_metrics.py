#!/usr/bin/env python3
"""
compute_conflict_metrics.py — Stage 6b: emit observability counters for the
conflict-resolution stage.

Reads `conflict/filtered_findings.json` (the cumulative filtered chain produced
by `resolve_conflicts`, which appends `conflict_suppressed` entries to the
prior `filtered_threshold` / `filtered_dedup` / `filtered_grader` carry-forward).
Writes a single `conflict/metrics.json` capturing skill-pair conflict frequency
for downstream observability.

Output schema:

    {
      "skill_pair_counts": {"<min>|<max>": <int>, ...},
      "total_suppressed": <int>,
      "cluster_count": <int>
    }

Skill-pair keys are direction-agnostic: each suppressed finding contributes one
count to the key `sorted([winner_skill_id, loser_skill_id]).join("|")`. Same-skill
conflicts (one skill emitting two contradictory findings) key as `<skill>|<skill>`
and are counted, not dropped — they're the diagnostic signal for "skill scope
overlaps with itself across files." `cluster_count` is the number of distinct
winner skill IDs across suppressions; we cannot recover exact cluster identity
from the filtered file alone, so this is a lower-bound proxy.

Fail-open posture: this script never `exit 1`s on unusual data. Missing input,
malformed JSON, malformed entries — all surface as zeroed or partial counters.
The downstream alerting layer (out of scope for this PRD) is responsible for
reacting to suspicious counts; this script's job is to emit them.

A summary JSON is also printed to stdout for orchestrator `outputs:` wiring:

    {"metrics_write_failed": <bool>, "total_suppressed": <int>,
     "cluster_count": <int>}

`metrics_write_failed` is the externally-observable signal for infrastructure
failures (read-only path, permission error, disk full): when the metrics file
itself cannot be written, the stdout channel still surfaces a `true` counter
so downstream alerting can detect the silent drop in observability data —
without exiting 1 (which would gate the pipeline on what is, by design, a
non-fatal stage).

Exit codes:
    0 — Always (including missing/malformed input and metrics-write failure).
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

CONFLICT_SUPPRESSED_OUTCOME = "conflict_suppressed"


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _load_findings(path: Path) -> list[dict[str, Any]]:
    """Load findings from `conflict/filtered_findings.json`.

    Returns `[]` on any structural failure (missing file, bad JSON, non-object
    root, non-list `findings`). The script is fail-open by design: counter
    emission must keep working on unusual data so the alerting layer has
    something to read.
    """
    if not path.exists():
        logger.info("Filtered findings file does not exist: %s", path)
        return []

    try:
        raw = path.read_text(encoding="utf-8")
    except OSError:
        logger.warning("Failed to read filtered findings file: %s", path, exc_info=True)
        return []

    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        logger.warning(
            "Filtered findings file is not valid JSON: %s", path, exc_info=True
        )
        return []

    if not isinstance(payload, dict):
        logger.warning(
            "Filtered findings root is not an object: %s (type=%s)",
            path,
            type(payload).__name__,
        )
        return []

    findings = payload.get("findings")
    if not isinstance(findings, list):
        logger.warning(
            "Filtered findings missing `findings` array: %s (type=%s)",
            path,
            type(findings).__name__,
        )
        return []

    cleaned: list[dict[str, Any]] = []
    for entry in findings:
        if isinstance(entry, dict):
            cleaned.append(entry)
    return cleaned


def compute_metrics(findings: list[dict[str, Any]]) -> dict[str, Any]:
    """Compute skill-pair counts, total suppressed, and distinct-winner count."""
    skill_pair_counts: dict[str, int] = {}
    distinct_winners: set[str] = set()
    total_suppressed = 0

    for finding in findings:
        if finding.get("grading_outcome") != CONFLICT_SUPPRESSED_OUTCOME:
            continue

        loser = finding.get("skill_id")
        winner = finding.get("conflict_winner_skill_id")
        if not isinstance(loser, str) or not loser:
            continue
        if not isinstance(winner, str) or not winner:
            continue

        key = "|".join(sorted([winner, loser]))
        skill_pair_counts[key] = skill_pair_counts.get(key, 0) + 1
        distinct_winners.add(winner)
        total_suppressed += 1

    return {
        "skill_pair_counts": skill_pair_counts,
        "total_suppressed": total_suppressed,
        "cluster_count": len(distinct_winners),
    }


def _write_metrics(path: Path, metrics: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(metrics, indent=2) + "\n", encoding="utf-8")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--filtered-findings",
        required=True,
        type=Path,
        help="Path to conflict/filtered_findings.json (the cumulative filtered "
        "chain emitted by resolve_conflicts).",
    )
    parser.add_argument(
        "--metrics-out",
        required=True,
        type=Path,
        help="Output path for conflict/metrics.json.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    findings = _load_findings(args.filtered_findings)
    metrics = compute_metrics(findings)

    metrics_write_failed = False
    try:
        _write_metrics(args.metrics_out, metrics)
    except OSError:
        metrics_write_failed = True
        logger.exception(
            "Failed to write metrics file: %s; surfacing metrics_write_failed=true on stdout",
            args.metrics_out,
        )

    summary = {
        "metrics_write_failed": metrics_write_failed,
        "total_suppressed": metrics["total_suppressed"],
        "cluster_count": metrics["cluster_count"],
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
