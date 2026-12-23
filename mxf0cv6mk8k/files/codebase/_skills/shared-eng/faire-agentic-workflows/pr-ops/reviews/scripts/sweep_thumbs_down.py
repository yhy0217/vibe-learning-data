#!/usr/bin/env python3
r"""Sweep human 👎 on Faire Review inline comments and group them by emitting skill.

Faire Review seeds one 👍 and one 👎 on every inline comment it posts
(`post_github_comments.SEED_REACTIONS`), so a human 👎 is
`reaction_minus_count >= 2` in `analytics.github.pull_request_review_comments`.
Every inline comment carries the hidden trailer
`[//]: # (faire-review-skill-id: …)` naming the skill, or orchestrator stage,
that produced it. Reactions never reach the Kinesis `pr_review_comments`
stream, so Snowflake's GitHub mirror (fresh within the hour) is the source.

This script reads one window of posted comments, attributes each to its skill,
counts posts and human 👎 per skill, applies the trigger thresholds, and writes
a JSON plan plus a Markdown summary on stdout. It does not run
`improve-faire-review`; the nightly workflow reads the plan and decides what
to run.

A skill is `triggered` when its `source` is `skill` (an id with a SKILL.md
to edit) and both
  * human 👎 >= --min-thumbs-down (default 2), and
  * human 👎 / posted >= --min-rate (default 0.10).

Orchestrator stages (`cursor_review`, the retired `codex_review`) have no
SKILL.md to edit. The cardinal rule of `improve-faire-review` is to keep the
orchestrator generic and fix domain noise in the emitting skill, so those are
reported with `source: orchestrator_stage` (or `unattributed` when the
trailer is missing) and never triggered. An orchestrator stage that crosses
the same thresholds is `escalated` instead: the summary lists its comments
for a human to run `improve-faire-review` on, since a stage-prompt change
needs review before it reaches every repo.

The window is whole US Eastern calendar days ending at today's midnight in
America/New_York, converted to UTC for the query. With --previous-plan it
starts where the last successful run's window ended, so a skipped or failed
run is swept by the next one; otherwise it is --since-days long (default one),
stretched back over any weekend days it starts on so it begins on a workday (a
Monday run covers Friday to Sunday). Consecutive runs never report the same
comment twice. The per-day thresholds are multiplied by the number of workdays
(Monday to Friday) the window covers, at least one, so a weekend adds nothing to
the bar.
Reactions do not move a comment's `updated_at`, so a 👎 given after its
comment's day has been swept is not seen.

Usage:
    uv run python pr-ops/reviews/scripts/sweep_thumbs_down.py \\
        --since-days 1 --plan-out plan.json --rows-out rows.json

    # Offline: skip Snowflake and replay rows written by --rows-out.
    uv run python pr-ops/reviews/scripts/sweep_thumbs_down.py \\
        --rows-json rows.json --plan-out plan.json

Snowflake credentials come from SNOWFLAKE_ACCOUNT, SNOWFLAKE_USER and
SNOWFLAKE_KEY_CONTENT (PEM private key), plus optional SNOWFLAKE_WAREHOUSE and
SNOWFLAKE_ROLE — the same variables `skill-testing/check_skill_name_uniqueness.py`
reads, served in GitHub Actions by the `SERV_PR_BOT_SNOWFLAKE_*` secrets.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import re
import sys
from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable, Mapping, Sequence
from zoneinfo import ZoneInfo

import snowflake.connector
from cryptography.hazmat.primitives import serialization
from finding_types import strip_finding_type_badge
from snowflake.connector import SnowflakeConnection

logger = logging.getLogger(__name__)

HUMAN_MINUS_MIN = 2
UNATTRIBUTED_SKILL = "unattributed"
ORCHESTRATOR_STAGES = frozenset({"cursor_review", "codex_review"})
DEFAULT_SINCE_DAYS = 1
DEFAULT_MIN_THUMBS_DOWN = 2
DEFAULT_MIN_RATE = 0.10
DEFAULT_MAX_DAYS = 14
SATURDAY = 5
EXCERPT_CHARS = 400
WINDOW_TIMEZONE = "America/New_York"
QUERY_TAG = "shared-eng:faire-review:sweep-thumbs-down"

# A footer line closes every inline comment, with the hidden trailers after
# it. It is small text (`<sub>`) naming the owning pod or the feedback link;
# older comments put it under a `---` rule, some opening "*Faire Review (AI)".
_FOOTER_LEAD = r"(?:\*Owned by the `[^`\n]+` pod\*|\[Feedback\? #ai-code-review\])"
_FOOTER_RE = re.compile(
    rf"\n(?:-{{3,}}\n(?:\*Faire Review \(AI\)|{_FOOTER_LEAD})|<sub>{_FOOTER_LEAD}).*",
    re.DOTALL,
)
# Inline comments open with a row of badges, a blank line, then the finding
# quoted inside a GitHub Alert (`post_github_comments`).
_ALERT_HEADER_RE = re.compile(r"^> \[!(?:CAUTION|WARNING|TIP|NOTE)\]$")
_FENCE_RE = re.compile(r"^(`{3,}|~{3,})")
# Comments with labeled fields leave the suggested action unquoted and fold a
# long description into a toggle (`post_github_comments._format_finding`).
_ACTION_LABEL_RE = re.compile(r"^\*\*Suggested action:\*\*", re.MULTILINE)
_DETAILS_RE = re.compile(
    r"^<details>\n<summary><b>([^<\n]+)</b></summary>\n\n(.*?)\n\n</details>$",
    re.MULTILINE | re.DOTALL,
)

# Snowflake pyformat binds: %(window_start)s, %(window_end)s (UTC, matching the
# mirror's TIMESTAMP_NTZ) and %(human_minus)s. Literal `%` in ILIKE patterns is
# doubled for the connector's formatter.
ROWS_SQL = """
SELECT
    c.id AS comment_id,
    r.full_name AS repo,
    i.number AS pr_number,
    TO_VARCHAR(c.created_at, 'YYYY-MM-DD"T"HH24:MI:SS') AS created_at,
    c.reaction_plus_count AS plus_count,
    c.reaction_minus_count AS minus_count,
    REGEXP_SUBSTR(
        c.body, 'faire-review-skill-id:[[:space:]]*([^)\\\\s]+)', 1, 1, 'e', 1
    ) AS skill_id,
    REGEXP_SUBSTR(
        c.body, 'faire-review-finding-id:[[:space:]]*([^)\\\\s]+)', 1, 1, 'e', 1
    ) AS finding_id,
    IFF(c.reaction_minus_count >= %(human_minus)s, c.body, NULL) AS body
FROM analytics.github.pull_request_review_comments c
JOIN analytics.github.pull_request p ON p.id = c.pull_request_id
JOIN analytics.github.issue i ON i.id = p.issue_id
JOIN analytics.github.repository r ON r.id = i.repository_id
WHERE c.body ILIKE '%%[//]: # (faire-review-bot)%%'
  AND c.parent_comment_id IS NULL
  AND c.created_at >= %(window_start)s::TIMESTAMP_NTZ
  AND c.created_at < %(window_end)s::TIMESTAMP_NTZ
"""


def comment_url(repo: str, pr_number: int, comment_id: int) -> str:
    return f"https://github.com/{repo}/pull/{pr_number}#discussion_r{comment_id}"


def skill_source(skill_id: str) -> str:
    if skill_id in ORCHESTRATOR_STAGES:
        return "orchestrator_stage"
    if skill_id == UNATTRIBUTED_SKILL:
        return "unattributed"
    return "skill"


def _fence_after(marker: str, line: str) -> str:
    """Return the open code fence marker after `line`; `marker` is the one before."""
    match = _FENCE_RE.match(line)
    if not match:
        return marker
    if not marker:
        return match.group(1)
    closes = (
        match.group(1)[0] == marker[0]
        and len(match.group(1)) >= len(marker)
        and not line[match.end() :].strip()
    )
    return "" if closes else marker


def _unquote(text: str) -> str:
    """Drop the blockquote markers of the last quoted block outside fenced code.

    Comments whose alert holds only the problem and whose fields have no labels
    put the suggested action in a blockquote after the plain-prose details.
    Quoted lines in the details stay as written.
    """
    if _ACTION_LABEL_RE.search(text):
        return text
    lines = text.split("\n")
    marker, block = "", range(0)
    start: int | None = None
    for i, line in enumerate(lines):
        if not marker and line.startswith(">"):
            start = i if start is None else start
            block = range(start, i + 1)
        else:
            start = None
        marker = _fence_after(marker, line)
    for i in block:
        lines[i] = lines[i][2:] if lines[i].startswith("> ") else lines[i][1:]
    return "\n".join(lines)


def _open_details(text: str) -> str:
    """Show a field folded into a `<details>` toggle behind its bold label."""

    def label(match: re.Match[str]) -> str:
        sep = "\n\n" if _FENCE_RE.match(match[2]) or match[2].startswith("- ") else " "
        return f"**{match[1]}:**{sep}{match[2]}"

    return _DETAILS_RE.sub(label, text)


def _read_fields(text: str) -> str:
    """Return the fields below the alert as plain text."""
    return _open_details(_unquote(text))


def _unwrap_alert(text: str) -> str:
    """Drop the badge row and the alert quoting under it.

    A body with no badges is returned unchanged, so an alert a person wrote is
    left alone. A P3 comment has badges and no alert.
    """
    body = strip_finding_type_badge(text)
    lines = body.split("\n")
    has_badges = is_p3 = body != text
    # Comments posted before the single badge row have a `<kbd>` badge line here.
    if len(lines) > 2 and lines[0].startswith("<kbd>") and not lines[1]:
        is_p3 = lines[0].startswith("<kbd>P3</kbd> ")
        lines = lines[2:]
        has_badges = True
    if not has_badges:
        return body
    if not _ALERT_HEADER_RE.match(lines[0]):
        return _read_fields("\n".join(lines)) if is_p3 else body
    end = 1
    while end < len(lines) and lines[end].startswith(">"):
        end += 1
    finding = [line[2:] if line.startswith("> ") else line[1:] for line in lines[1:end]]
    rest = "\n".join(lines[end:]).strip()
    return "\n".join(finding) + (f"\n\n{_read_fields(rest)}" if rest else "")


def strip_review_markup(body: str) -> str:
    """Return the finding text without badges, alert quoting, footer, or trailers."""
    text = _unwrap_alert(_FOOTER_RE.sub("", body).strip())
    if len(text) > EXCERPT_CHARS:
        text = text[: EXCERPT_CHARS - 1].rstrip() + "…"
    return text


def build_plan(
    rows: Iterable[Mapping[str, Any]],
    *,
    min_thumbs_down: int = DEFAULT_MIN_THUMBS_DOWN,
    min_rate: float = DEFAULT_MIN_RATE,
) -> dict[str, Any]:
    """Group comment rows by skill and decide which skills cross the thresholds."""
    repos: defaultdict[str, Counter[str]] = defaultdict(Counter)
    comments: defaultdict[str, list[dict[str, Any]]] = defaultdict(list)
    for row in rows:
        skill_id = row.get("skill_id") or UNATTRIBUTED_SKILL
        repo = str(row["repo"])
        repos[skill_id][repo] += 1
        minus_count = int(row.get("minus_count") or 0)
        if minus_count < HUMAN_MINUS_MIN:
            continue
        comments[skill_id].append(
            {
                "url": comment_url(repo, int(row["pr_number"]), int(row["comment_id"])),
                "repo": repo,
                "pr_number": int(row["pr_number"]),
                "created_at": row.get("created_at"),
                "minus_count": minus_count,
                "plus_count": int(row.get("plus_count") or 0),
                "finding_id": row.get("finding_id"),
                "excerpt": strip_review_markup(str(row.get("body") or "")),
            }
        )

    skills: list[dict[str, Any]] = []
    for skill_id, skill_comments in comments.items():
        skill_comments.sort(
            key=lambda c: (c["created_at"] or "", c["url"]), reverse=True
        )
        posted = repos[skill_id].total()
        thumbs_down = len(skill_comments)
        rate = thumbs_down / posted
        source = skill_source(skill_id)
        reason = None
        if thumbs_down >= min_thumbs_down and rate >= min_rate:
            reason = (
                f"human 👎 {thumbs_down} >= {min_thumbs_down} "
                f"and rate {rate:.0%} >= {min_rate:.0%}"
            )
        triggered = source == "skill" and reason is not None
        escalated = source == "orchestrator_stage" and reason is not None
        skills.append(
            {
                "skill_id": skill_id,
                "source": source,
                "posted": posted,
                "thumbs_down": thumbs_down,
                "rate": round(rate, 4),
                "repos": dict(repos[skill_id].most_common()),
                "triggered": triggered,
                "escalated": escalated,
                "trigger_reason": reason if triggered or escalated else None,
                "comments": skill_comments,
            }
        )
    skills.sort(key=lambda s: (s["triggered"], s["thumbs_down"]), reverse=True)

    return {
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "thresholds": {
            "min_thumbs_down": min_thumbs_down,
            "min_rate": min_rate,
        },
        "totals": {
            "posted": sum(counter.total() for counter in repos.values()),
            "thumbs_down": sum(s["thumbs_down"] for s in skills),
            "triggered_skills": sum(1 for s in skills if s["triggered"]),
            "escalated_stages": sum(1 for s in skills if s["escalated"]),
        },
        "skills": skills,
    }


def render_summary(plan: Mapping[str, Any]) -> str:
    """Markdown for the workflow step summary: triggered skills first, then the rest."""
    totals = plan["totals"]
    thresholds = plan["thresholds"]
    lines = [
        f"## Faire Review 👎 sweep — comments created {plan['window']['start']} to {plan['window']['end']} UTC "
        f"({plan['window']['days']} day(s) ending at midnight {plan['window']['timezone']})",
        "",
        f"{totals['thumbs_down']} human 👎 on {totals['posted']} posted comments; "
        f"{totals['triggered_skills']} skill(s) triggered, "
        f"{totals['escalated_stages']} orchestrator stage(s) escalated.",
        f"Trigger: ≥{thresholds['min_thumbs_down']} human 👎 and a 👎 rate ≥{thresholds['min_rate']:.0%} "
        f"(per-day count × {window_workdays(plan['window'])} workday(s)).",
        "",
        "| Skill | Posted | Human 👎 | Rate | Triggered |",
        "|---|---:|---:|---:|---|",
    ]
    for skill in plan["skills"]:
        if skill["escalated"]:
            status = f"escalated: {skill['trigger_reason']}"
        else:
            status = skill["trigger_reason"] or (
                "below threshold"
                if skill["source"] == "skill"
                else skill["source"].replace("_", " ")
            )
        lines.append(
            f"| `{skill['skill_id']}` | {skill['posted']} | {skill['thumbs_down']} | "
            f"{skill['rate']:.1%} | {status} |"
        )
    for skill in plan["skills"]:
        if skill["triggered"]:
            heading = f"### `{skill['skill_id']}`"
        elif skill["escalated"]:
            heading = (
                f"### `{skill['skill_id']}` (orchestrator stage: run "
                "`improve-faire-review` on these by hand)"
            )
        else:
            continue
        lines += ["", heading, ""]
        for comment in skill["comments"]:
            excerpt = comment["excerpt"].replace("\n", " ")
            lines.append(f"- {comment['url']}: {excerpt}")
    return "\n".join(lines) + "\n"


def _load_private_key(key_content: str) -> bytes:
    pem = key_content.replace("\\n", "\n").encode()
    private_key = serialization.load_pem_private_key(pem, password=None)
    return private_key.private_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )


def connect_to_snowflake() -> SnowflakeConnection:
    """Open a Snowflake connection from the SNOWFLAKE_* environment variables."""
    required = ("SNOWFLAKE_ACCOUNT", "SNOWFLAKE_USER", "SNOWFLAKE_KEY_CONTENT")
    missing = [name for name in required if not os.environ.get(name)]
    if missing:
        raise RuntimeError(
            f"Missing Snowflake environment variables: {', '.join(missing)}"
        )
    options: dict[str, Any] = {
        "account": os.environ["SNOWFLAKE_ACCOUNT"],
        "user": os.environ["SNOWFLAKE_USER"],
        "private_key": _load_private_key(os.environ["SNOWFLAKE_KEY_CONTENT"]),
        "session_parameters": {"QUERY_TAG": QUERY_TAG},
    }
    for env_name, option in (
        ("SNOWFLAKE_WAREHOUSE", "warehouse"),
        ("SNOWFLAKE_ROLE", "role"),
    ):
        if value := os.environ.get(env_name):
            options[option] = value
    return snowflake.connector.connect(**options)


def day_window(
    since_days: int = DEFAULT_SINCE_DAYS,
    *,
    resume_from: str | None = None,
    max_days: int = DEFAULT_MAX_DAYS,
    now: datetime | None = None,
) -> dict[str, Any]:
    """Whole Eastern days ending at today's midnight, as UTC bounds for the query.

    `resume_from` is the previous run's `window.end` (UTC): the window then starts
    there instead of `since_days` back, capped at `max_days`, and is empty when that
    run already covered today.
    """
    tz = ZoneInfo(WINDOW_TIMEZONE)
    local_end = (now or datetime.now(timezone.utc)).astimezone(tz)
    local_end = local_end.replace(hour=0, minute=0, second=0, microsecond=0)
    local_start = local_end - timedelta(days=since_days)
    while since_days > 0 and local_start.weekday() >= SATURDAY:
        local_start -= timedelta(days=1)
    if resume_from:
        resumed = datetime.strptime(resume_from, "%Y-%m-%dT%H:%M:%S")
        resumed = resumed.replace(tzinfo=timezone.utc).astimezone(tz)
        local_start = max(min(resumed, local_end), local_end - timedelta(days=max_days))
    return {
        "start": local_start.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S"),
        "end": local_end.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S"),
        "days": (local_end.date() - local_start.date()).days,
        "workdays": sum(
            1
            for offset in range((local_end.date() - local_start.date()).days)
            if (local_start.date() + timedelta(days=offset)).weekday() < SATURDAY
        ),
        "timezone": WINDOW_TIMEZONE,
    }


def window_workdays(window: Mapping[str, Any]) -> int:
    """Workdays the window covers, at least one; older plans without the field count days."""
    return max(1, int(window.get("workdays", window.get("days", 1))))


def previous_window_end(plan_path: Path | None) -> str | None:
    """`window.end` of the previous run's plan, or None when there is no usable plan."""
    if plan_path is None or not plan_path.is_file():
        return None
    try:
        end = json.loads(plan_path.read_text(encoding="utf-8"))["window"]["end"]
        datetime.strptime(end, "%Y-%m-%dT%H:%M:%S")
    except (OSError, ValueError, KeyError, TypeError):
        logger.warning(
            "Ignoring %s: no usable window.end; using the default window", plan_path
        )
        return None
    logger.info("Resuming from the previous plan's window end %s UTC", end)
    return str(end)


def fetch_rows(window: Mapping[str, Any]) -> list[dict[str, Any]]:
    """Run ROWS_SQL and return one dict per posted inline comment in the window."""
    binds = {
        "window_start": window["start"],
        "window_end": window["end"],
        "human_minus": HUMAN_MINUS_MIN,
    }
    with connect_to_snowflake() as connection, connection.cursor() as cursor:
        cursor.execute(ROWS_SQL, binds)
        columns = [column[0].lower() for column in cursor.description]
        return [dict(zip(columns, record, strict=True)) for record in cursor.fetchall()]


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n", 1)[0])
    source = parser.add_mutually_exclusive_group()
    source.add_argument(
        "--since-days",
        type=int,
        default=DEFAULT_SINCE_DAYS,
        help=f"whole {WINDOW_TIMEZONE} days before today to read from Snowflake (default {DEFAULT_SINCE_DAYS})",
    )
    source.add_argument(
        "--rows-json",
        type=Path,
        help="replay rows written by --rows-out instead of querying Snowflake",
    )
    parser.add_argument(
        "--plan-out", type=Path, required=True, help="where to write the JSON plan"
    )
    parser.add_argument(
        "--rows-out",
        type=Path,
        help="also write the fetched rows and their window as JSON (for replay)",
    )
    parser.add_argument(
        "--previous-plan",
        type=Path,
        help="the last successful run's plan.json; the window resumes from its window.end",
    )
    parser.add_argument(
        "--max-days",
        type=int,
        default=DEFAULT_MAX_DAYS,
        help=f"cap on the resumed window (default {DEFAULT_MAX_DAYS})",
    )
    parser.add_argument(
        "--min-thumbs-down", type=int, default=DEFAULT_MIN_THUMBS_DOWN, help="per day"
    )
    parser.add_argument("--min-rate", type=float, default=DEFAULT_MIN_RATE)
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    logging.basicConfig(
        level=logging.INFO, format="%(levelname)s %(message)s", stream=sys.stderr
    )
    args = parse_args(argv)
    if args.rows_json is not None:
        dump = json.loads(args.rows_json.read_text(encoding="utf-8"))
        rows, window = dump["rows"], dump["window"]
        logger.info("Loaded %d rows from %s", len(rows), args.rows_json)
    else:
        window = day_window(
            args.since_days,
            resume_from=previous_window_end(args.previous_plan),
            max_days=args.max_days,
        )
        rows = fetch_rows(window) if window["days"] > 0 else []
        logger.info(
            "Fetched %d posted comments created %s to %s UTC",
            len(rows),
            window["start"],
            window["end"],
        )
    if args.rows_out is not None:
        dump = {"window": window, "rows": rows}
        args.rows_out.write_text(json.dumps(dump, indent=2) + "\n", encoding="utf-8")

    workdays = window_workdays(window)
    plan = build_plan(
        rows,
        min_thumbs_down=args.min_thumbs_down * workdays,
        min_rate=args.min_rate,
    )
    plan["thresholds"]["per_day"] = {"min_thumbs_down": args.min_thumbs_down}
    plan["window"] = window
    args.plan_out.write_text(
        json.dumps(plan, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    print(render_summary(plan), end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
