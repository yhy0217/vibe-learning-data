"""Each skill's recent acceptance rate, shown on its badge in Faire Review comments.

`build_skill_health.py` writes `skill_health.json` from Snowflake:
per skill, how many of its inline comments over the last `WINDOW_DAYS` the
acceptance judge rated actionable (`judged`), and how many of those the author
addressed in full or in part (`accepted`). That is the acceptance definition of
`sweep_low_acceptance.py` and `acceptance-by-skill.sql`.

The weekly low-acceptance sweep publishes the file as the only commit on
shared-eng's `PUBLISHED_REF` branch. The poster fetches it from there with its
GitHub App token (`fetch_skill_health`), or reads a local file
(`load_skill_health`), and draws the skill badge as
`<skill> | 82% acted on`, its right part shaded from pale yellow at
`PALEST_RATE` and below to vibrant green at `GREENEST_RATE` and above. A skill under `MIN_JUDGED` judged comments, a file
older than `MAX_AGE_DAYS`, or a missing, unreachable or malformed file gets the plain skill
badge: a stale or thin rate is worse than none.

Stdlib only: the poster imports this module.
"""

from __future__ import annotations

import colorsys
import http.client
import json
import logging
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Mapping

import finding_types

logger = logging.getLogger(__name__)

WINDOW_DAYS = 28
MIN_JUDGED = 10
MAX_AGE_DAYS = 21
# The badge color runs from pale yellow to vibrant green between these rates.
# Below PALEST_RATE a skill is already well under the weekly sweep's 50%
# trigger, so lower rates get no paler.
PALEST_RATE = 0.3
GREENEST_RATE = 0.9
# (hue in degrees, saturation, lightness) of each end, for light and dark mode.
# Green ends: GitHub's success green #1a7f37 in light mode, #2e9e48 (near
# GitHub's #2ea043) in dark mode.
_LIGHT_ENDS = ((52.0, 0.90, 0.85), (137.0, 0.66, 0.30))
_DARK_ENDS = ((50.0, 0.45, 0.32), (134.0, 0.55, 0.40))

PUBLISHED_REPO = "Faire/shared-eng"
PUBLISHED_REF = "faire-review/skill-health"
PUBLISHED_PATH = "skill_health.json"
FETCH_TIMEOUT_SECONDS = 5


def _count(value: Any) -> int | None:
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        return None
    return value


def _parse_generated_at(value: Any) -> datetime | None:
    if not isinstance(value, str):
        return None
    try:
        parsed = datetime.fromisoformat(value)
    except ValueError:
        return None
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=timezone.utc)


def parse_skill_health(
    raw: Any, *, source: str, now: datetime | None = None
) -> dict[str, dict[str, int]]:
    """Map skill id to `{"accepted": n, "judged": m}` for skills with enough judged comments.

    Never raises. Malformed or stale content yields `{}`, so every comment
    posts with the plain skill badge.
    """
    if not isinstance(raw, dict) or not isinstance(raw.get("skills"), dict):
        logger.warning(
            "skill health from %s has no skills map; plain skill badges", source
        )
        return {}

    generated_at = _parse_generated_at(raw.get("generated_at"))
    now = now or datetime.now(timezone.utc)
    if generated_at is None or now - generated_at > timedelta(days=MAX_AGE_DAYS):
        logger.warning(
            "skill health from %s is missing `generated_at` or older than %d days; "
            "plain skill badges",
            source,
            MAX_AGE_DAYS,
        )
        return {}

    health: dict[str, dict[str, int]] = {}
    for skill_id, counts in raw["skills"].items():
        if not isinstance(skill_id, str) or not isinstance(counts, Mapping):
            continue
        accepted = _count(counts.get("accepted"))
        judged = _count(counts.get("judged"))
        if accepted is None or judged is None or accepted > judged:
            continue
        if judged >= MIN_JUDGED:
            health[skill_id] = {"accepted": accepted, "judged": judged}
    logger.info("skill health: %d skills with a rate from %s", len(health), source)
    return health


def load_skill_health(
    path: Path | None, *, now: datetime | None = None
) -> dict[str, dict[str, int]]:
    """Read skill health from a local file. Never raises; see `parse_skill_health`."""
    if path is None:
        return {}
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        logger.info("no skill health file at %s; plain skill badges", path)
        return {}
    except (OSError, ValueError) as err:
        logger.warning(
            "could not read skill health from %s (%s); plain skill badges",
            path,
            type(err).__name__,
        )
        return {}
    return parse_skill_health(raw, source=str(path), now=now)


def published_url() -> str:
    return (
        f"https://api.github.com/repos/{PUBLISHED_REPO}/contents/{PUBLISHED_PATH}"
        f"?ref={urllib.parse.quote(PUBLISHED_REF, safe='')}"
    )


def fetch_skill_health(
    token: str, *, now: datetime | None = None
) -> dict[str, dict[str, int]]:
    """Fetch the published skill health from GitHub. Never raises.

    Any failure (no branch yet, no access, a timeout, bad JSON) logs one line
    and yields `{}`, so posting goes on with plain skill badges.
    """
    url = published_url()
    request = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github.raw+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    try:
        with urllib.request.urlopen(  # nosec B310
            request, timeout=FETCH_TIMEOUT_SECONDS
        ) as response:
            raw = json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as err:
        logger.warning(
            "could not fetch skill health (HTTP %s from %s); plain skill badges",
            err.code,
            url,
        )
        return {}
    except (OSError, ValueError, http.client.HTTPException) as err:
        logger.warning(
            "could not fetch skill health (%s from %s); plain skill badges",
            type(err).__name__,
            url,
        )
        return {}
    return parse_skill_health(raw, source=f"{PUBLISHED_REPO}@{PUBLISHED_REF}", now=now)


def _blend(ends: tuple[tuple[float, float, float], ...], t: float) -> str:
    (h0, s0, l0), (h1, s1, l1) = ends
    red, green, blue = colorsys.hls_to_rgb(
        (h0 + (h1 - h0) * t) / 360, l0 + (l1 - l0) * t, s0 + (s1 - s0) * t
    )
    return "".join(f"{round(channel * 255):02x}" for channel in (red, green, blue))


def rate_colors(rate: float) -> tuple[str, str]:
    """(light, dark) hex colors for `rate`, pale yellow to vibrant green."""
    t = (rate - PALEST_RATE) / (GREENEST_RATE - PALEST_RATE)
    t = min(max(t, 0.0), 1.0)
    return _blend(_LIGHT_ENDS, t), _blend(_DARK_ENDS, t)


def render_skill_badge(
    skill_id: str,
    *,
    href: str | None = None,
    health: Mapping[str, int] | None = None,
    pr_bot_base_url: str | None = None,
) -> str:
    """Render the skill badge, with its acceptance rate when `health` has one."""
    if not health:
        return finding_types.render_badge(
            skill_id, href=href, pr_bot_base_url=pr_bot_base_url
        )
    accepted, judged = health["accepted"], health["judged"]
    rate = accepted / judged
    percent = round(rate * 100)
    return finding_types.render_badge(
        skill_id,
        message=f"{percent}% acted on",
        colors=rate_colors(rate),
        label_tone="neutral",
        href=href,
        alt=(
            f"{skill_id}: {percent}% acted on "
            f"({accepted} of {judged} over the last {WINDOW_DAYS} days)"
        ),
    )
