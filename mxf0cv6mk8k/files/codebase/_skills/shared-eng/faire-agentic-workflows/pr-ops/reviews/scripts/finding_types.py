"""Finding types and the badges that open a review comment.

The decision model picks one type per finding (`finding_type_questions.json`,
asked by `score_findings_shadow.py --question-set finding_type`). This module
turns that pick into a small badge at the top of the GitHub comment, draws the
other badges on that row (`render_badge`), and reads the picks back from the
scorer's artifact.

Badges are drawn by Faire's pr-bot service when it serves them publicly, and
by img.shields.io otherwise. A posted comment keeps the image URLs it was
posted with, so `resolve_badge_base_url` picks the host once per posting run,
before any comment is rendered. A two-part badge (`P1 | Edge case`, a skill
with its acceptance rate) is always drawn by shields: pr-bot's route takes one
label.

Each badge links to what it means: the priority, type and low-confidence
badges to their section of `BADGES.md`, the skill badge to its SKILL.md.

`tests/test_finding_types.py` fails when the labels here and the options in
`finding_type_questions.json` drift apart.
"""

from __future__ import annotations

import html
import http.client
import json
import logging
import re
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

FINDING_TYPE_QUESTION_ID = "finding_type"
# The model's "none of these" option. It never gets a badge.
NO_BADGE_TYPE = "other"

FINDING_TYPE_LABELS: dict[str, str] = {
    "edge_case": "Edge case",
    "mismatch": "Mismatch",
    "doc_vs_code": "Doc vs. code",
    "repo_rule": "Repo rule",
    "doc_outside_diff": "Doc outside the diff",
    "test_coverage": "Test coverage",
    "pr_vs_code": "PR vs. code",
    "state_or_timing": "State or timing",
}

# Where a run's badges come from. `auto` uses pr-bot when its probe passes.
BADGE_SOURCES = ("auto", "shields", "pr-bot")
DEFAULT_PR_BOT_BASE_URL = "https://pr-bot.faire.team"
# Short, so an unreachable pr-bot costs the run at most a few seconds.
PR_BOT_PROBE_TIMEOUT_SECONDS = 3

# pr-bot owns the colors of each tone; the URL names only the tone.
_PR_BOT_BADGE_PATH = "/badge/v1/{tone}/{label}.{theme}.svg"
_PR_BOT_PROBE_PATH = "/badge/v1/neutral/probe.light.svg"
# Labels the pr-bot route accepts. Any other label is drawn by shields.
_PR_BOT_LABEL_RE = re.compile(r"[A-Za-z0-9 ._-]{1,40}")

_BADGE_URL = "https://img.shields.io/badge/{path}?style=flat"

BADGES_DOC_URL = (
    "https://github.com/Faire/shared-eng/blob/main/"
    "faire-agentic-workflows/pr-ops/reviews/BADGES.md"
)
PRIORITY_DOC_URL = f"{BADGES_DOC_URL}#priority-and-type"
LOW_CONFIDENCE_DOC_URL = f"{BADGES_DOC_URL}#low-confidence"

# (light, dark) shields colors of each tone.
_SHIELDS_COLORS = {
    "danger": ("cf222e", "da3633"),
    "warning": ("9a6700", "9e6a03"),
    "caution": ("eac54f", "e3b341"),
    "info": ("ddf4ff", "1b4b91"),
    "neutral": ("57606a", "6e7681"),
}

# Tones pr-bot has no palette for, and the pr-bot tone that draws each.
_PR_BOT_TONES = {"caution": "warning"}

# Badge tone by priority level; other levels are neutral.
_PRIORITY_TONES = {0: "danger", 1: "danger", 2: "warning"}

# Keep equal to the threshold in the reviewer prompt's `problem_summary` rule.
LOW_CONFIDENCE_THRESHOLD = 0.3

# The badges are always the first thing in the body, together on one row,
# each optionally wrapped in a link. Comments posted before that had the type
# badge on a row of its own.
_BADGE_ROW_RE = re.compile(
    r"\A\s*(?:(?:<a [^>]*>)?<picture>.*?</picture>(?:</a>)?\s*)+", re.DOTALL
)


def _shields_part(text: str) -> str:
    escaped = text.replace("-", "--").replace("_", "__")
    return urllib.parse.quote(escaped, safe="")


def _shields_url(
    label: str,
    color: str,
    *,
    message: str | None = None,
    label_color: str | None = None,
) -> str:
    parts = [_shields_part(label)]
    if message is not None:
        parts.append(_shields_part(message))
    url = _BADGE_URL.format(path="-".join([*parts, color]))
    return f"{url}&labelColor={label_color}" if label_color else url


def _pr_bot_url(base_url: str, label: str, tone: str, theme: str) -> str:
    return base_url.rstrip("/") + _PR_BOT_BADGE_PATH.format(
        tone=tone, label=urllib.parse.quote(label, safe=""), theme=theme
    )


def render_finding_type_badge(
    finding_type: Any, *, pr_bot_base_url: str | None = None
) -> str:
    """Render a light/dark `<picture>` badge, or "" when there is none to show.

    Returns "" for a missing or unknown type and for `other`. The `alt` text
    is the label, so email and mobile notifications still name the type.
    """
    if not isinstance(finding_type, str):
        return ""
    label = FINDING_TYPE_LABELS.get(finding_type)
    if label is None:
        return ""
    return render_badge(
        label, "info", href=PRIORITY_DOC_URL, pr_bot_base_url=pr_bot_base_url
    )


def render_badge(
    label: str,
    tone: str = "neutral",
    *,
    message: str | None = None,
    label_tone: str | None = None,
    colors: tuple[str, str] | None = None,
    href: str | None = None,
    alt: str | None = None,
    pr_bot_base_url: str | None = None,
) -> str:
    """Render `label` as a light/dark `<picture>` badge in `tone`.

    With `message`, the badge has two parts: `label` on the left in
    `label_tone` (shields' grey when None) and `message` on the right in
    `tone`. `colors`, a (light, dark) pair of hex colors, overrides `tone`
    and draws the badge with shields. With `href`, the badge is a link.

    With `pr_bot_base_url`, a one-part badge comes from pr-bot, unless the
    label is one its route rejects. Otherwise it comes from img.shields.io.
    The `alt` text defaults to the label (and message), so email and mobile
    notifications still show it when the image does not load.
    """
    if (
        message is None
        and colors is None
        and pr_bot_base_url
        and _PR_BOT_LABEL_RE.fullmatch(label)
    ):
        pr_bot_tone = _PR_BOT_TONES.get(tone, tone)
        dark_url = _pr_bot_url(pr_bot_base_url, label, pr_bot_tone, "dark")
        light_url = _pr_bot_url(pr_bot_base_url, label, pr_bot_tone, "light")
    else:
        light, dark = colors or _SHIELDS_COLORS[tone]
        label_light, label_dark = (
            _SHIELDS_COLORS[label_tone] if label_tone else (None, None)
        )
        dark_url = _shields_url(label, dark, message=message, label_color=label_dark)
        light_url = _shields_url(label, light, message=message, label_color=label_light)
    if alt is None:
        alt = label if message is None else f"{label}: {message}"
    picture = (
        "<picture>"
        f'<source media="(prefers-color-scheme: dark)" '
        f'srcset="{html.escape(dark_url, quote=True)}">'
        f'<img alt="{html.escape(alt, quote=True)}" '
        f'src="{html.escape(light_url, quote=True)}">'
        "</picture>"
    )
    if href is None:
        return picture
    return f'<a href="{html.escape(href, quote=True)}">{picture}</a>'


def render_priority_badge(
    priority: int,
    finding_type: Any = None,
    *,
    pr_bot_base_url: str | None = None,
) -> str:
    """Render the `P<priority>` badge: red for P0 and P1, amber for P2.

    With a known `finding_type` (not `other`), the type is the badge's right
    part: `P1 | Edge case`. Under pr-bot, which draws one-part badges only,
    the type gets a badge of its own instead.
    """
    tone = _PRIORITY_TONES.get(priority, "neutral")
    type_label = (
        FINDING_TYPE_LABELS.get(finding_type) if isinstance(finding_type, str) else None
    )
    if type_label is None or pr_bot_base_url:
        badge = render_badge(
            f"P{priority}",
            tone,
            href=PRIORITY_DOC_URL,
            pr_bot_base_url=pr_bot_base_url,
        )
        if type_label is None:
            return badge
        type_badge = render_finding_type_badge(
            finding_type, pr_bot_base_url=pr_bot_base_url
        )
        return f"{badge} {type_badge}"
    return render_badge(
        f"P{priority}",
        "info",
        message=type_label,
        label_tone=tone,
        href=PRIORITY_DOC_URL,
    )


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """Report a redirect as an HTTP error instead of following it."""

    def redirect_request(self, *args: Any, **kwargs: Any) -> None:
        return None


def _probe_opener() -> urllib.request.OpenerDirector:
    return urllib.request.build_opener(_NoRedirect)


def probe_pr_bot_badges(base_url: str) -> str | None:
    """Return why pr-bot cannot serve badges publicly, or None when it can.

    Sends one unauthenticated GET for the probe badge and passes only a direct
    200 whose content type is `image/svg+xml`. A redirect fails the probe,
    since the host answers with a login page until the route is public.
    """
    url = base_url.rstrip("/") + _PR_BOT_PROBE_PATH
    try:
        request = urllib.request.Request(url, headers={"Accept": "image/svg+xml"})
        with _probe_opener().open(  # nosec B310
            request, timeout=PR_BOT_PROBE_TIMEOUT_SECONDS
        ) as response:
            status = response.status
            content_type = response.headers.get("Content-Type", "")
    except urllib.error.HTTPError as err:
        return f"HTTP {err.code} from {url}"
    except (OSError, http.client.HTTPException, ValueError) as err:
        return f"{type(err).__name__} from {url}: {err}"
    if status != 200:
        return f"HTTP {status} from {url}"
    if not content_type.lower().startswith("image/svg+xml"):
        return f"content type {content_type or 'missing'!r} from {url}"
    return None


def resolve_badge_base_url(source: str, base_url: str) -> str | None:
    """Pick where this run's badges come from and log the choice in one line.

    Returns the pr-bot base URL to draw badges with, or None for img.shields.io.
    `shields` and `pr-bot` force that host without a probe; `auto` probes
    pr-bot and falls back to shields when the probe fails.
    """
    base_url = base_url.rstrip("/")
    if source == "shields":
        logger.info("comment badges: img.shields.io (badge source `shields`)")
        return None
    if source == "pr-bot":
        logger.info("comment badges: %s (badge source `pr-bot`)", base_url)
        return base_url
    reason = probe_pr_bot_badges(base_url)
    if reason is not None:
        logger.warning(
            "comment badges: img.shields.io; pr-bot badge probe failed (%s)", reason
        )
        return None
    logger.info("comment badges: %s (pr-bot badge probe passed)", base_url)
    return base_url


def is_low_confidence(confidence: Any) -> bool:
    """Return whether `confidence` is a number below `LOW_CONFIDENCE_THRESHOLD`.

    A missing, non-numeric or NaN value is not low confidence.
    """
    if isinstance(confidence, bool) or not isinstance(confidence, (int, float)):
        return False
    return confidence < LOW_CONFIDENCE_THRESHOLD


def render_low_confidence_badge(
    confidence: Any, *, pr_bot_base_url: str | None = None
) -> str:
    """Render the yellow `low-confidence` badge, or "" when it does not apply.

    pr-bot has no yellow tone, so its badge is drawn in its `warning` tone.
    """
    if not is_low_confidence(confidence):
        return ""
    return render_badge(
        "low-confidence",
        "caution",
        href=LOW_CONFIDENCE_DOC_URL,
        pr_bot_base_url=pr_bot_base_url,
    )


def strip_finding_type_badge(body: str) -> str:
    """Return a comment body without its leading row of badges, if it has one."""
    return _BADGE_ROW_RE.sub("", body, count=1)


def load_finding_types(path: Path | None) -> dict[str, str]:
    """Map finding ID to its picked type from the scorer's artifact.

    Never raises. A missing, unreadable or malformed artifact yields `{}`, so
    comments post without badges. Only known types are kept.
    """
    if path is None:
        return {}
    try:
        raw = json.loads(path.read_text(encoding="utf-8", errors="replace"))
    except FileNotFoundError:
        # Expected when finding-type badges are switched off.
        return {}
    except (OSError, ValueError) as err:
        logger.warning(
            "could not read finding types from %s (%s); posting without badges",
            path,
            type(err).__name__,
        )
        return {}

    records = raw.get("findings") if isinstance(raw, dict) else None
    if not isinstance(records, list):
        logger.warning(
            "finding types artifact %s has no findings list; posting without badges",
            path,
        )
        return {}

    picked: dict[str, str] = {}
    for record in records:
        if not isinstance(record, dict):
            continue
        finding_id = record.get("id")
        choices = record.get("choices")
        if not isinstance(finding_id, str) or not isinstance(choices, dict):
            continue
        finding_type = choices.get(FINDING_TYPE_QUESTION_ID)
        if isinstance(finding_type, str) and finding_type in FINDING_TYPE_LABELS:
            picked[finding_id] = finding_type
    return picked
