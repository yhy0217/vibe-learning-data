#!/usr/bin/env python3
r"""Write `skill_health.json`: each skill's acceptance over the last 28 days.

Reads every inline Faire Review comment posted in the window with the same
query and skill attribution as `sweep_low_acceptance.py`, and counts per skill:

  * posted   = inline comments posted
  * judged   = actionable verdicts addressed `full`, `partial` or `none`
  * accepted = actionable verdicts addressed `full` or `partial`

`post_github_comments.py` reads the file through `skill_health.py` and shows
`accepted / judged` on each comment's skill badge. Comments without a verdict
yet are left out of both counts, as in the sweep. Orchestrator stages and
unattributed comments are not skills and are left out.

Usage (from faire-agentic-workflows):
    uv run python pr-ops/reviews/scripts/build_skill_health.py --out skill_health.json

    # Offline: replay rows written by --rows-out.
    uv run python pr-ops/reviews/scripts/build_skill_health.py --rows-json rows.json \\
        --out skill_health.json

Snowflake credentials are the SNOWFLAKE_* variables `sweep_thumbs_down.py` reads.
"""

from __future__ import annotations

import argparse
import json
import logging
import sys
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable, Mapping, Sequence

from skill_health import WINDOW_DAYS
from sweep_low_acceptance import (
    ACCEPTED_LEVELS,
    JUDGED_LEVELS,
    UNKNOWN_SKILL,
    fetch_rows,
)
from sweep_thumbs_down import day_window, skill_source

logger = logging.getLogger(__name__)


def build_health(
    rows: Iterable[Mapping[str, Any]],
    *,
    window: Mapping[str, Any],
    now: datetime | None = None,
) -> dict[str, Any]:
    """Count posted, judged and accepted comments per skill."""
    counts: defaultdict[str, dict[str, int]] = defaultdict(
        lambda: {"posted": 0, "judged": 0, "accepted": 0}
    )
    for row in rows:
        skill_id = str(row.get("source_skill") or "")
        if skill_id in ("", UNKNOWN_SKILL) or skill_source(skill_id) != "skill":
            continue
        skill = counts[skill_id]
        skill["posted"] += 1
        level = row.get("verdict_addressed_level")
        if row.get("verdict_actionable") and level in JUDGED_LEVELS:
            skill["judged"] += 1
            if level in ACCEPTED_LEVELS:
                skill["accepted"] += 1
    return {
        "generated_at": (now or datetime.now(timezone.utc)).isoformat(
            timespec="seconds"
        ),
        "window": {"start": window["start"], "end": window["end"]},
        "skills": {skill_id: counts[skill_id] for skill_id in sorted(counts)},
    }


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n", 1)[0])
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument(
        "--rows-json", type=Path, help="replay rows written by --rows-out"
    )
    parser.add_argument("--rows-out", type=Path)
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    logging.basicConfig(
        level=logging.INFO, format="%(levelname)s %(message)s", stream=sys.stderr
    )
    args = parse_args(argv)
    if args.rows_json is not None:
        dump = json.loads(args.rows_json.read_text(encoding="utf-8"))
        rows, window = dump["rows"], dump["window"]
    else:
        window = day_window(WINDOW_DAYS)
        rows = fetch_rows(window)
        logger.info(
            "Fetched %d posted comments %s to %s UTC",
            len(rows),
            window["start"],
            window["end"],
        )
    if args.rows_out is not None:
        args.rows_out.write_text(
            json.dumps({"window": window, "rows": rows}, indent=2, default=str) + "\n",
            encoding="utf-8",
        )
    health = build_health(rows, window=window)
    args.out.write_text(json.dumps(health, indent=2) + "\n", encoding="utf-8")
    logger.info("Wrote %d skills to %s", len(health["skills"]), args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
