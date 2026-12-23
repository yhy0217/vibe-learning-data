"""Unit tests for `build_skill_health.py`."""

from __future__ import annotations

import json
from datetime import datetime, timezone
from pathlib import Path

import build_skill_health
import skill_health

WINDOW = {"start": "2026-11-05T05:00:00", "end": "2026-12-03T05:00:00"}


def _row(skill: str | None, actionable: bool | None, level: str | None) -> dict:
    return {
        "source_skill": skill,
        "verdict_actionable": actionable,
        "verdict_addressed_level": level,
    }


def test_build_health_counts_posted_judged_and_accepted_per_skill() -> None:
    rows = [
        _row("a", True, "full"),
        _row("a", True, "partial"),
        _row("a", True, "none"),
        _row("a", False, "none"),
        _row("a", True, "obsolete"),
        _row("a", None, None),
        _row("b", True, "none"),
        _row("unknown", True, "full"),
        _row(None, True, "full"),
        _row("codex_review", True, "full"),
        _row("unattributed", True, "full"),
    ]

    health = build_skill_health.build_health(
        rows, window=WINDOW, now=datetime(2026, 12, 3, tzinfo=timezone.utc)
    )

    assert health == {
        "generated_at": "2026-12-03T00:00:00+00:00",
        "window": WINDOW,
        "skills": {
            "a": {"posted": 6, "judged": 3, "accepted": 2},
            "b": {"posted": 1, "judged": 1, "accepted": 0},
        },
    }


def test_main_replays_rows_into_a_file_the_poster_reads(tmp_path: Path) -> None:
    rows = tmp_path / "rows.json"
    rows.write_text(
        json.dumps(
            {"window": WINDOW, "rows": [_row("a", True, "full")] * 12},
        ),
        encoding="utf-8",
    )
    out = tmp_path / "skill_health.json"

    assert build_skill_health.main(["--rows-json", str(rows), "--out", str(out)]) == 0
    assert skill_health.load_skill_health(out) == {"a": {"accepted": 12, "judged": 12}}
