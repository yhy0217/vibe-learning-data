#!/usr/bin/env python3
"""check-context-availability.py — Probe context sources for /spec-plan-update.

Reports presence, freshness, and basic metadata for the three optional context
sources that feed Step 2 (`/spec-plan-update`):

- ``deviation-records.json`` from ``/spec-apply --retro``
- ``candidates.json`` from a previous Full-context discovery run
- Slack channel configuration in ``spec.json`` (no live message read here)

Side-effect free against the spec directory: it only reads. Output is a JSON
report on stdout plus a human-readable checklist on stderr so the agent can
forward both to the user before Step 2.

Exits:
  0 — always (the script never errors on missing optional sources)
  1 — only if the spec directory itself is invalid (handled by validate_spec_dir)
"""

from __future__ import annotations

import argparse
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir

DEVIATION_STALE_DAYS = 7
DISCOVER_STALE_DAYS = 7


def _file_age_days(path: Path, *, now: datetime) -> int | None:
    if not path.is_file():
        return None
    mtime = datetime.fromtimestamp(path.stat().st_mtime, tz=timezone.utc)
    delta = now - mtime
    return int(delta.total_seconds() // 86_400)


def _safe_load_json(path: Path) -> dict | list | None:
    if not path.is_file():
        return None
    try:
        with open(path, "r") as f:
            return json.load(f)
    except (OSError, json.JSONDecodeError):
        return None


def _deviation_record_count(payload: dict | list | None) -> int:
    if isinstance(payload, dict):
        records = payload.get("records") or payload.get("deviations") or []
        return len(records) if isinstance(records, list) else 0
    if isinstance(payload, list):
        return len(payload)
    return 0


def _candidate_count(payload: dict | list | None) -> int:
    if isinstance(payload, dict):
        candidates = payload.get("candidates") or []
        return len(candidates) if isinstance(candidates, list) else 0
    return 0


def _slack_channel_id(spec_json: dict | None) -> str | None:
    if not isinstance(spec_json, dict):
        return None
    spec_block = (
        spec_json.get("spec") if isinstance(spec_json.get("spec"), dict) else spec_json
    )
    slack = spec_block.get("slack_channel") if isinstance(spec_block, dict) else None
    if not isinstance(slack, dict):
        return None
    channel_id = slack.get("id")
    return channel_id if isinstance(channel_id, str) and channel_id else None


def _execution_engine(spec_json: dict | None) -> str:
    if not isinstance(spec_json, dict):
        return "samurai"
    engine = spec_json.get("execution_engine")
    if isinstance(engine, str) and engine in {"samurai", "orca"}:
        return engine
    return "samurai"


def build_report(spec_dir: Path, *, now: datetime | None = None) -> dict:
    now = now or datetime.now(tz=timezone.utc)

    deviation_path = spec_dir / ".local" / "spec-apply" / "deviation-records.json"
    candidates_path = spec_dir / ".local" / "spec-discover-work" / "candidates.json"
    spec_json_path = spec_dir / "spec.json"

    deviation_payload = _safe_load_json(deviation_path)
    deviation_age = _file_age_days(deviation_path, now=now)
    deviation_present = deviation_payload is not None
    deviation_count = _deviation_record_count(deviation_payload)
    deviation_stale = deviation_age is not None and deviation_age > DEVIATION_STALE_DAYS

    candidates_payload = _safe_load_json(candidates_path)
    candidates_age = _file_age_days(candidates_path, now=now)
    candidates_present = candidates_payload is not None
    candidates_count = _candidate_count(candidates_payload)
    candidates_stale = (
        candidates_age is not None and candidates_age > DISCOVER_STALE_DAYS
    )

    spec_payload = _safe_load_json(spec_json_path)
    slack_channel_id = _slack_channel_id(spec_payload)
    execution_engine = _execution_engine(spec_payload)

    spec_id = spec_dir.name
    if isinstance(spec_payload, dict):
        spec_block = (
            spec_payload.get("spec")
            if isinstance(spec_payload.get("spec"), dict)
            else spec_payload
        )
        if isinstance(spec_block, dict) and isinstance(spec_block.get("id"), str):
            spec_id = spec_block["id"]

    return {
        "spec_id": spec_id,
        "execution_engine": execution_engine,
        "sources": {
            "deviation_records": {
                "present": deviation_present,
                "stale_days": deviation_age,
                "stale_threshold_days": DEVIATION_STALE_DAYS,
                "is_stale": deviation_stale,
                "record_count": deviation_count,
            },
            "discover_candidates": {
                "present": candidates_present,
                "stale_days": candidates_age,
                "stale_threshold_days": DISCOVER_STALE_DAYS,
                "is_stale": candidates_stale,
                "candidate_count": candidates_count,
            },
            "slack_channel": {
                "configured": slack_channel_id is not None,
                "channel_id": slack_channel_id,
            },
        },
    }


def render_checklist(report: dict) -> str:
    sources = report.get("sources") or {}
    lines = [f"Available context for {report.get('spec_id', '<unknown>')}:"]

    dev = sources.get("deviation_records") or {}
    if dev.get("present"):
        age = dev.get("stale_days")
        age_str = f"{age}d old" if isinstance(age, int) else "unknown age"
        marker = "WARN" if dev.get("is_stale") else "OK"
        lines.append(
            f"  [{marker}] Retro deviations: {dev.get('record_count', 0)} records ({age_str})"
        )
        if dev.get("is_stale"):
            lines.append(
                f"  [WARN] Retro stale (>{dev.get('stale_threshold_days', DEVIATION_STALE_DAYS)}d): re-run /spec-apply --retro?"
            )
    else:
        lines.append(
            "  [MISS] Retro deviations: no deviation-records.json — /spec-apply --retro improves accuracy"
        )

    cand = sources.get("discover_candidates") or {}
    if cand.get("present"):
        age = cand.get("stale_days")
        age_str = f"{age}d old" if isinstance(age, int) else "unknown age"
        marker = "WARN" if cand.get("is_stale") else "OK"
        lines.append(
            f"  [{marker}] Discover-work candidates: {cand.get('candidate_count', 0)} PRs ({age_str})"
        )
        if cand.get("is_stale"):
            lines.append(
                f"  [WARN] Candidates stale (>{cand.get('stale_threshold_days', DISCOVER_STALE_DAYS)}d): re-run discovery in Full mode"
            )
    else:
        lines.append(
            "  [MISS] Discover-work: no candidates.json — Full mode will scan PRs now"
        )

    slack = sources.get("slack_channel") or {}
    if slack.get("configured"):
        lines.append(
            f"  [OK]   Slack channel configured (id={slack.get('channel_id')})"
        )
    else:
        lines.append("  [SKIP] Slack: no channel configured in spec.json")

    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    add_path_flags(parser)
    parser.add_argument(
        "--quiet",
        action="store_true",
        help="Skip printing the checklist on stderr.",
    )
    args = parser.parse_args()

    if args.spec_dir is None:
        print("Error: --spec-dir is required", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)

    report = build_report(spec_dir)
    if not args.quiet:
        print(render_checklist(report), file=sys.stderr)
    print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
