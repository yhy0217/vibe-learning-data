"""Unit tests for `skill_health.py`."""

from __future__ import annotations

import email.message
import http.client
import io
import json
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import finding_types
import pytest
import skill_health

NOW = datetime(2026, 12, 3, 12, tzinfo=timezone.utc)
# The real fetch, kept before the autouse fixture in `conftest.py` replaces it.
FETCH = skill_health.fetch_skill_health


def _write(path: Path, payload: Any) -> Path:
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


def _health_file(tmp_path: Path, skills: Any, *, age_days: float = 1) -> Path:
    generated_at = (NOW - timedelta(days=age_days)).isoformat(timespec="seconds")
    return _write(
        tmp_path / "skill_health.json",
        {"generated_at": generated_at, "skills": skills},
    )


def test_load_keeps_skills_with_enough_judged_comments(tmp_path: Path) -> None:
    path = _health_file(
        tmp_path,
        {
            "enough": {"posted": 30, "judged": 10, "accepted": 7},
            "thin": {"posted": 30, "judged": 9, "accepted": 9},
            "more-accepted-than-judged": {"judged": 10, "accepted": 11},
            "negative": {"judged": 10, "accepted": -1},
            "boolean": {"judged": True, "accepted": 1},
            "not-a-map": 3,
        },
    )

    assert skill_health.load_skill_health(path, now=NOW) == {
        "enough": {"accepted": 7, "judged": 10}
    }


@pytest.mark.parametrize("age_days", [skill_health.MAX_AGE_DAYS + 1, 400])
def test_a_stale_file_is_ignored(tmp_path: Path, age_days: float) -> None:
    path = _health_file(
        tmp_path, {"s": {"judged": 20, "accepted": 10}}, age_days=age_days
    )

    assert skill_health.load_skill_health(path, now=NOW) == {}


@pytest.mark.parametrize(
    "content",
    [
        "not json",
        "[]",
        "{}",
        json.dumps({"skills": {"s": {"judged": 20, "accepted": 10}}}),
        json.dumps({"generated_at": "yesterday", "skills": {}}),
        json.dumps({"generated_at": NOW.isoformat(), "skills": []}),
    ],
)
def test_load_fails_open(tmp_path: Path, content: str) -> None:
    path = tmp_path / "skill_health.json"
    path.write_text(content, encoding="utf-8")

    assert skill_health.load_skill_health(path, now=NOW) == {}
    assert skill_health.load_skill_health(tmp_path / "missing.json", now=NOW) == {}
    assert skill_health.load_skill_health(tmp_path, now=NOW) == {}
    assert skill_health.load_skill_health(None, now=NOW) == {}


@pytest.mark.parametrize("rate", [0.0, 0.1, 0.29, skill_health.PALEST_RATE])
def test_rates_at_or_below_the_floor_share_the_palest_yellow(rate: float) -> None:
    assert skill_health.rate_colors(rate) == ("fbf2b6", "766a2d")


@pytest.mark.parametrize("rate", [skill_health.GREENEST_RATE, 0.95, 1.0])
def test_rates_at_or_above_the_top_share_the_greenest_green(rate: float) -> None:
    assert skill_health.rate_colors(rate) == ("1a7f37", "2e9e48")


def test_colors_change_gradually_between_the_ends() -> None:
    steps = [
        skill_health.rate_colors(rate / 100)
        for rate in range(round(skill_health.PALEST_RATE * 100), 91)
    ]

    assert len(set(steps)) == len(steps)
    for (light_a, _), (light_b, _) in zip(steps, steps[1:]):
        channels = zip(bytes.fromhex(light_a), bytes.fromhex(light_b))
        assert max(abs(a - b) for a, b in channels) <= 16


def test_skill_badge_shows_the_rate_as_its_right_part() -> None:
    badge = skill_health.render_skill_badge(
        "languages-python",
        href="https://github.com/x/SKILL.md",
        health={"accepted": 41, "judged": 50},
    )

    assert badge.startswith('<a href="https://github.com/x/SKILL.md"><picture>')
    assert (
        'src="https://img.shields.io/badge/languages--python-82%25%20acted%20on-1da12a'
        '?style=flat&amp;labelColor=57606a"'
    ) in badge
    assert "-82%25%20acted%20on-2e9933?style=flat&amp;labelColor=6e7681" in badge
    assert (
        'alt="languages-python: 82% acted on (41 of 50 over the last 28 days)"'
    ) in badge


def test_skill_badge_without_health_is_the_plain_badge() -> None:
    assert skill_health.render_skill_badge(
        "languages-python"
    ) == finding_types.render_badge("languages-python")
    assert skill_health.render_skill_badge(
        "languages-python", href="https://e.example"
    ) == finding_types.render_badge("languages-python", href="https://e.example")


class _Response(io.BytesIO):
    def __enter__(self) -> _Response:
        return self

    def __exit__(self, *_args: object) -> None:
        return None


def test_fetch_reads_the_published_branch(monkeypatch: pytest.MonkeyPatch) -> None:
    requests: list[urllib.request.Request] = []
    body = {
        "generated_at": (NOW - timedelta(days=2)).isoformat(),
        "skills": {"s": {"judged": 12, "accepted": 6}},
    }

    def fake_urlopen(request: urllib.request.Request, timeout: float) -> _Response:
        assert timeout == skill_health.FETCH_TIMEOUT_SECONDS
        requests.append(request)
        return _Response(json.dumps(body).encode("utf-8"))

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert FETCH("ghs_x", now=NOW) == {"s": {"accepted": 6, "judged": 12}}
    assert requests[0].full_url == (
        "https://api.github.com/repos/Faire/shared-eng/contents/skill_health.json"
        "?ref=faire-review%2Fskill-health"
    )
    assert requests[0].get_header("Authorization") == "Bearer ghs_x"
    assert requests[0].get_header("Accept") == "application/vnd.github.raw+json"


@pytest.mark.parametrize(
    "failure",
    [
        urllib.error.HTTPError("u", 404, "Not Found", email.message.Message(), None),
        urllib.error.URLError("timed out"),
        TimeoutError("timed out"),
        http.client.IncompleteRead(b"{"),
        http.client.BadStatusLine("garbage"),
    ],
)
def test_fetch_fails_open(monkeypatch: pytest.MonkeyPatch, failure: Exception) -> None:
    def fake_urlopen(request: urllib.request.Request, timeout: float) -> _Response:
        raise failure

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert FETCH("ghs_x", now=NOW) == {}


def test_fetch_fails_open_on_bad_json(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(
        urllib.request, "urlopen", lambda request, timeout: _Response(b"<html>")
    )

    assert FETCH("ghs_x", now=NOW) == {}
