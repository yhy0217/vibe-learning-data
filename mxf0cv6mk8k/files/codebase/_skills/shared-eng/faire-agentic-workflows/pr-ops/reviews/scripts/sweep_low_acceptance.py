#!/usr/bin/env python3
r"""Weekly Faire Review sweep: skills whose comments engineers rarely act on.

Reads every inline Faire Review comment posted over the last whole US Eastern
week, with its latest `llm_verdict` from the acceptance judge, and attributes it
to the skill that produced it (the `ai_reviewer_findings` row for its finding,
else the comment's `faire-review-skill-id` trailer). Acceptance matches the
Faire Review resolution rate and `skills/improve-faire-review/references/acceptance-by-skill.sql`:

  * accepted = actionable verdict addressed `full` or `partial`
  * judged   = actionable verdict addressed `full`, `partial` or `none`

A skill is `triggered` when its `source` is `skill`, it posted at least
--min-posted comments of which at least --min-judged have a verdict, its
acceptance is at most --max-acceptance (defaults 20, 10 and 0.5), and its
SKILL.md does not set `always_review: true`. The judged floor keeps a skill
whose comments mostly await a verdict from triggering on a handful of them. Skills that
review every PR are left to the nightly thumbs-down sweep, so a broad reviewer
is not rewritten from a low rate alone.

Each triggered skill carries the --max-comments most recent rejected comments
(actionable, addressed `none`) as its evidence, in the same plan shape as
`sweep_thumbs_down.py`, with `"signal": "rejected"`, so the improve job reads
either plan.

Usage:
    uv run python pr-ops/reviews/scripts/sweep_low_acceptance.py \\
        --plan-out plan.json --rows-out rows.json --skills-root ..

    # Offline: skip Snowflake and replay rows written by --rows-out. Repo-level
    # `always_review` is still read with `gh`; a failed lookup is logged and
    # treated as not always_review.
    uv run python pr-ops/reviews/scripts/sweep_low_acceptance.py \\
        --rows-json rows.json --plan-out plan.json --skills-root ..

Snowflake credentials are the SNOWFLAKE_* variables `sweep_thumbs_down.py` reads.
"""

from __future__ import annotations

import argparse
import json
import logging
import re
import subprocess  # nosec B404
import sys
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable, Mapping, Sequence

import yaml
from skill_frontmatter import (
    extract_yaml_frontmatter,
    iter_module_skill_paths,
    load_frontmatter,
    review_field,
)
from sweep_thumbs_down import (
    connect_to_snowflake,
    day_window,
    skill_source,
    strip_review_markup,
)

logger = logging.getLogger(__name__)

REMOTE_LOOKUP_TIMEOUT_SECONDS = 30

SIGNAL = "rejected"
WINDOW_DAYS = 7
DEFAULT_MIN_POSTED = 20
DEFAULT_MIN_JUDGED = 10
DEFAULT_MAX_ACCEPTANCE = 0.5
DEFAULT_MAX_COMMENTS = 20
ACCEPTED_LEVELS = frozenset({"full", "partial"})
JUDGED_LEVELS = ACCEPTED_LEVELS | {"none"}
UNKNOWN_SKILL = "unknown"
_COMMENT_URL_RE = re.compile(
    r"^https://github\.com/([^/]+/[^/]+)/pull/(\d+)#discussion_r\d+$"
)

# Snowflake pyformat binds: %(window_start)s and %(window_end)s (UTC, matching
# the mirror's TIMESTAMP_NTZ). Literal `%` in ILIKE patterns is doubled.
ROWS_SQL = """
WITH posted AS (
    SELECT repo, pr_number, comment_url, MIN(created_at) AS posted_at
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'posted'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%%#discussion_r%%'
    GROUP BY 1, 2, 3
    HAVING MIN(created_at) >= %(window_start)s::TIMESTAMP_NTZ
       AND MIN(created_at) < %(window_end)s::TIMESTAMP_NTZ
),
latest_verdict AS (
    SELECT repo, pr_number, comment_url, verdict_actionable, verdict_addressed_level
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'llm_verdict'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%%#discussion_r%%'
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY repo, pr_number, comment_url ORDER BY created_at DESC
    ) = 1
),
github_inline AS (
    SELECT
        c.id AS comment_id,
        c.body,
        REGEXP_SUBSTR(
            c.body, 'faire-review-finding-id:[[:space:]]*([^)\\\\s]+)', 1, 1, 'e', 1
        ) AS finding_id,
        REGEXP_SUBSTR(
            c.body, 'faire-review-skill-id:[[:space:]]*([^)\\\\s]+)', 1, 1, 'e', 1
        ) AS skill_from_trailer
    FROM analytics.github.pull_request_review_comments c
    WHERE c.created_at >= %(window_start)s::TIMESTAMP_NTZ
      AND (c.body ILIKE '%%[//]: # (faire-review-bot)%%'
           OR c.body ILIKE '%%faire-review-skill-id:%%')
),
latest_posted_finding AS (
    SELECT finding_id, source_skill
    FROM analytics.kinesis.ai_reviewer_findings
    WHERE posted = TRUE AND finding_id IS NOT NULL
    QUALIFY ROW_NUMBER() OVER (PARTITION BY finding_id ORDER BY created_at DESC) = 1
)
SELECT
    p.comment_url,
    TO_VARCHAR(p.posted_at, 'YYYY-MM-DD"T"HH24:MI:SS') AS posted_at,
    v.verdict_actionable,
    v.verdict_addressed_level,
    COALESCE(pf.source_skill, g.skill_from_trailer, 'unknown') AS source_skill,
    g.finding_id,
    IFF(v.verdict_actionable AND v.verdict_addressed_level = 'none', g.body, NULL) AS body
FROM posted p
LEFT JOIN latest_verdict v USING (repo, pr_number, comment_url)
LEFT JOIN github_inline g
    ON p.comment_url = 'https://github.com/Faire/' || p.repo || '/pull/'
        || p.pr_number::STRING || '#discussion_r' || g.comment_id::STRING
LEFT JOIN latest_posted_finding pf ON pf.finding_id = g.finding_id
"""


def local_always_review(skills_root: Path) -> dict[str, bool]:
    """`always_review` of every skill under skills_root (the shared-eng checkout), by name."""
    paths = set(skills_root.glob("skills/*/SKILL.md"))
    paths.update(skills_root.glob("faire-agentic-workflows/**/skills/*/SKILL.md"))
    paths.update(iter_module_skill_paths(skills_root))
    flags: dict[str, bool] = {}
    for path in paths:
        meta = load_frontmatter(path)
        if meta and meta.get("name"):
            flags[str(meta["name"])] = review_field(meta, "always_review") is True
    return flags


def remote_always_review(skill_id: str, repo: str) -> bool | None:
    """`always_review` of `<repo>/.agents/skills/<skill>/SKILL.md`; None when it cannot be read.

    Reads with `gh` and the job's read-only App token, so a repo-level skill outside
    shared-eng (such as datascience's `data-pr-review`) is reported correctly. A module
    skill nested deeper is not found here; the improve job checks it in its own checkout.
    """
    try:
        proc = subprocess.run(  # nosec B603 B607
            [
                "gh",
                "api",
                "-H",
                "Accept: application/vnd.github.raw",
                f"repos/{repo}/contents/.agents/skills/{skill_id}/SKILL.md",
            ],
            capture_output=True,
            text=True,
            check=False,
            timeout=REMOTE_LOOKUP_TIMEOUT_SECONDS,
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        logger.warning("Could not read %s's %s skill: %s", repo, skill_id, exc)
        return None
    if proc.returncode != 0:
        logger.warning(
            "Could not read %s's %s skill: %s",
            repo,
            skill_id,
            proc.stderr.strip()[:200],
        )
        return None
    block = extract_yaml_frontmatter(proc.stdout)
    try:
        meta = yaml.safe_load(block) if block else None
    except yaml.YAMLError as exc:
        logger.warning("Could not parse %s's %s frontmatter: %s", repo, skill_id, exc)
        return None
    if not isinstance(meta, dict):
        logger.warning("%s's %s skill has no frontmatter", repo, skill_id)
        return None
    return review_field(meta, "always_review") is True


def always_review_skills(
    rows: Iterable[Mapping[str, Any]], skills_root: Path, min_posted: int
) -> set[str]:
    """Skills that set `always_review: true`, in shared-eng or in the repos they posted in.

    Only skills with at least min_posted comments are looked up remotely, since only
    they can trigger.
    """
    local = local_always_review(skills_root)
    posted: defaultdict[str, int] = defaultdict(int)
    repos: defaultdict[str, set[str]] = defaultdict(set)
    for row in rows:
        skill = str(row.get("source_skill") or UNKNOWN_SKILL)
        posted[skill] += 1
        if match := _COMMENT_URL_RE.match(str(row.get("comment_url") or "")):
            repos[skill].add(match.group(1))
    found = {name for name, flag in local.items() if flag}
    for skill, count in posted.items():
        if (
            skill in local
            or skill == UNKNOWN_SKILL
            or count < min_posted
            or skill_source(skill) != "skill"
        ):
            continue
        for repo in sorted(repos[skill] - {"Faire/shared-eng"}):
            flag = remote_always_review(skill, repo)
            if flag is not None:
                if flag:
                    found.add(skill)
                break
    return found


def is_rejected(row: Mapping[str, Any]) -> bool:
    return (
        bool(row.get("verdict_actionable"))
        and row.get("verdict_addressed_level") == "none"
    )


def build_plan(
    rows: Iterable[Mapping[str, Any]],
    *,
    always_review: set[str],
    min_posted: int = DEFAULT_MIN_POSTED,
    min_judged: int = DEFAULT_MIN_JUDGED,
    max_acceptance: float = DEFAULT_MAX_ACCEPTANCE,
    max_comments: int = DEFAULT_MAX_COMMENTS,
) -> dict[str, Any]:
    """Group comment rows by skill and pick the low-acceptance skills with their rejected comments."""
    by_skill: defaultdict[str, list[Mapping[str, Any]]] = defaultdict(list)
    for row in rows:
        by_skill[str(row.get("source_skill") or UNKNOWN_SKILL)].append(row)

    skills: list[dict[str, Any]] = []
    for skill_id, skill_rows in by_skill.items():
        judged = [
            r
            for r in skill_rows
            if r.get("verdict_actionable")
            and r.get("verdict_addressed_level") in JUDGED_LEVELS
        ]
        accepted = sum(
            1 for r in judged if r.get("verdict_addressed_level") in ACCEPTED_LEVELS
        )
        acceptance = accepted / len(judged) if judged else None
        source = "unattributed" if skill_id == UNKNOWN_SKILL else skill_source(skill_id)
        reason = None
        if (
            source == "skill"
            and skill_id not in always_review
            and len(skill_rows) >= min_posted
            and len(judged) >= min_judged
            and acceptance is not None
            and acceptance <= max_acceptance
        ):
            reason = f"acceptance {acceptance:.0%} <= {max_acceptance:.0%} over {len(judged)} judged"
        rejected = []
        for row in sorted(
            skill_rows, key=lambda r: str(r.get("posted_at") or ""), reverse=True
        ):
            match = _COMMENT_URL_RE.match(str(row.get("comment_url") or ""))
            if not is_rejected(row) or match is None:
                continue
            rejected.append(
                {
                    "url": row["comment_url"],
                    "repo": match.group(1),
                    "pr_number": int(match.group(2)),
                    "created_at": row.get("posted_at"),
                    "finding_id": row.get("finding_id"),
                    "excerpt": strip_review_markup(str(row.get("body") or "")),
                }
            )
        skills.append(
            {
                "skill_id": skill_id,
                "source": source,
                "posted": len(skill_rows),
                "judged": len(judged),
                "accepted": accepted,
                "acceptance": round(acceptance, 4) if acceptance is not None else None,
                "always_review": skill_id in always_review,
                "triggered": reason is not None and bool(rejected),
                "trigger_reason": reason if rejected else None,
                "rejected": len(rejected),
                "comments": rejected[:max_comments] if reason else [],
            }
        )
    skills.sort(
        key=lambda s: (
            s["triggered"],
            -(s["acceptance"] if s["acceptance"] is not None else 1),
            s["posted"],
        ),
        reverse=True,
    )
    return {
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "signal": SIGNAL,
        "thresholds": {
            "min_posted": min_posted,
            "min_judged": min_judged,
            "max_acceptance": max_acceptance,
            "max_comments": max_comments,
        },
        "totals": {
            "posted": sum(s["posted"] for s in skills),
            "judged": sum(s["judged"] for s in skills),
            "triggered_skills": sum(1 for s in skills if s["triggered"]),
        },
        "skills": skills,
    }


def skill_status(skill: Mapping[str, Any]) -> str:
    if skill["triggered"]:
        return str(skill["trigger_reason"])
    if skill["always_review"]:
        return "always_review"
    if skill["source"] != "skill":
        return str(skill["source"]).replace("_", " ")
    return "above threshold"


def render_summary(plan: Mapping[str, Any]) -> str:
    """Markdown for the workflow step summary: triggered skills first."""
    window, totals, thresholds = plan["window"], plan["totals"], plan["thresholds"]
    lines = [
        f"## Faire Review low-acceptance sweep — comments posted {window['start']} to {window['end']} UTC",
        "",
        f"{totals['judged']} judged of {totals['posted']} posted comments; "
        f"{totals['triggered_skills']} skill(s) triggered.",
        f"Trigger: acceptance ≤{thresholds['max_acceptance']:.0%} over ≥{thresholds['min_posted']} posts "
        f"and ≥{thresholds['min_judged']} judged, "
        "and `always_review` is not true.",
        "",
        "| Skill | Posted | Judged | Acceptance | Rejected | Triggered |",
        "|---|---:|---:|---:|---:|---|",
    ]
    for skill in plan["skills"]:
        if skill["posted"] < thresholds["min_posted"] and not skill["triggered"]:
            continue
        rate = "n/a" if skill["acceptance"] is None else f"{skill['acceptance']:.1%}"
        status = skill_status(skill)
        lines.append(
            f"| `{skill['skill_id']}` | {skill['posted']} | {skill['judged']} | {rate} | "
            f"{skill['rejected']} | {status} |"
        )
    return "\n".join(lines) + "\n"


def fetch_rows(window: Mapping[str, Any]) -> list[dict[str, Any]]:
    """Run ROWS_SQL and return one dict per inline comment posted in the window."""
    binds = {"window_start": window["start"], "window_end": window["end"]}
    with connect_to_snowflake() as connection, connection.cursor() as cursor:
        cursor.execute(ROWS_SQL, binds)
        columns = [column[0].lower() for column in cursor.description]
        return [dict(zip(columns, record, strict=True)) for record in cursor.fetchall()]


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n", 1)[0])
    parser.add_argument(
        "--rows-json", type=Path, help="replay rows written by --rows-out"
    )
    parser.add_argument("--plan-out", type=Path, required=True)
    parser.add_argument("--rows-out", type=Path)
    parser.add_argument(
        "--skills-root",
        type=Path,
        required=True,
        help="shared-eng checkout whose SKILL.md files say which skills set always_review",
    )
    parser.add_argument("--min-posted", type=int, default=DEFAULT_MIN_POSTED)
    parser.add_argument("--min-judged", type=int, default=DEFAULT_MIN_JUDGED)
    parser.add_argument("--max-acceptance", type=float, default=DEFAULT_MAX_ACCEPTANCE)
    parser.add_argument("--max-comments", type=int, default=DEFAULT_MAX_COMMENTS)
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
        if not any(r.get("verdict_addressed_level") for r in rows):
            logger.warning(
                "No posted comment joined a verdict; is comment_url masked for this Snowflake role?"
            )
    if args.rows_out is not None:
        args.rows_out.write_text(
            json.dumps({"window": window, "rows": rows}, indent=2) + "\n",
            encoding="utf-8",
        )
    plan = build_plan(
        rows,
        always_review=always_review_skills(rows, args.skills_root, args.min_posted),
        min_posted=args.min_posted,
        min_judged=args.min_judged,
        max_acceptance=args.max_acceptance,
        max_comments=args.max_comments,
    )
    plan["window"] = window
    args.plan_out.write_text(
        json.dumps(plan, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    print(render_summary(plan), end="")
    return 0


if __name__ == "__main__":
    sys.exit(main())
