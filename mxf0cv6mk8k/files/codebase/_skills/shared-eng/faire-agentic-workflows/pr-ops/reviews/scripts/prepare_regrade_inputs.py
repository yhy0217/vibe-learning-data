#!/usr/bin/env python3
"""
prepare_regrade_inputs.py — pre-filter the `grade_low_confidence` fan-out to
concerns that actually have a primary verdict on disk.

`evaluate_acceptance` runs with `on_error: continue`, so a rate-limited
Cursor agent open leaves some concerns with no
`acceptance/<idx>.json` file at all. Before this script existed,
`grade_low_confidence` iterated the full representatives array regardless,
which meant every missing-verdict concern still paid for a Claude Opus
CreateAgent open just to discover the file is missing and stop — spending
scarce shared-quota slots on a guaranteed no-op exactly when the quota is
already under pressure from the upstream failures. This script reads which
`acceptance/<idx>.json` files actually landed and builds the regrade
fan-out list deterministically, so the loop never launches an agent for a
concern the primary pass never judged.

Reads:
    --concern-map     concern_map.json (written by
                       prepare_concern_representatives.py):
                       {"concerns": [{"representative": {..., "idx": N}, ...}]}
    --acceptance-dir  Directory of primary-verdict files
                       (acceptance/<idx>.json), one per judged concern.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"regrade_inputs": [...], "skipped_missing_verdict": M}

`regrade_inputs` entries have the same shape as
`prepare_concern_representatives.representatives` (the representative
comment plus `concern_id` and `member_count`), so `grade_low_confidence`'s
prompt needs no changes beyond its `for.items` source.

Exit codes:
    0 — Success (including the empty-input case).
    1 — Missing/malformed concern-map input or read failure.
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


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _load_concerns(path: Path) -> list[dict[str, Any]]:
    """Load the concerns array from concern_map.json.

    Returns an empty list when the file is missing (treated as "no
    concerns to regrade" rather than an error — mirrors
    prepare_concern_representatives' own fail-open contract).
    """
    if not path.exists():
        logger.info("Concern map does not exist; treating as no concerns: %s", path)
        return []

    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read concern map: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Concern map is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Concern map root must be a JSON object: {path}")

    concerns = payload.get("concerns")
    if not isinstance(concerns, list):
        logger.warning(
            "Concern map has no `concerns` array (got type=%s); treating as empty",
            type(concerns).__name__,
        )
        return []
    return [c for c in concerns if isinstance(c, dict)]


def _has_primary_verdict(acceptance_dir: Path, idx: int) -> bool:
    """Return True iff acceptance/<idx>.json exists and is readable JSON.

    Content validity beyond "parses as JSON" is deliberately not checked
    here — grade_low_confidence's own confidence/actionable branches
    already handle a structurally-odd-but-present verdict. This filter's
    only job is to keep a *missing* file from ever reaching a spawned
    agent.
    """
    path = acceptance_dir / f"{idx}.json"
    if not path.exists():
        return False
    try:
        json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return False
    return True


def build_regrade_inputs(
    concerns: list[dict[str, Any]],
    acceptance_dir: Path,
) -> tuple[list[dict[str, Any]], int]:
    """Filter concerns to those with a primary verdict on disk.

    Returns (regrade_inputs, skipped_missing_verdict_count).
    """
    inputs: list[dict[str, Any]] = []
    skipped = 0
    for concern in concerns:
        representative = concern.get("representative")
        if not isinstance(representative, dict):
            skipped += 1
            continue
        idx = representative.get("idx")
        if not isinstance(idx, int) or isinstance(idx, bool):
            skipped += 1
            continue
        if not _has_primary_verdict(acceptance_dir, idx):
            skipped += 1
            continue
        inputs.append(
            {
                **representative,
                "concern_id": concern.get("concern_id"),
                "member_count": concern.get("member_count"),
            }
        )
    return inputs, skipped


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--concern-map",
        required=True,
        type=Path,
        help="Path to concern_map.json (output of prepare_concern_representatives.py).",
    )
    parser.add_argument(
        "--acceptance-dir",
        required=True,
        type=Path,
        help="Directory of primary-verdict files written by evaluate_acceptance.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    try:
        concerns = _load_concerns(args.concern_map)
    except ValueError as err:
        logger.error("%s", err)
        return 1

    regrade_inputs, skipped = build_regrade_inputs(concerns, args.acceptance_dir)
    if skipped:
        logger.info(
            "Skipping %d concern(s) with no primary verdict on disk "
            "(evaluate_acceptance iteration failed or never ran)",
            skipped,
        )

    json.dump(
        {"regrade_inputs": regrade_inputs, "skipped_missing_verdict": skipped},
        sys.stdout,
        indent=2,
    )
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
