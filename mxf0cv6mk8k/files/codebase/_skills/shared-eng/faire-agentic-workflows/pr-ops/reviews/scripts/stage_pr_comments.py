#!/usr/bin/env python3
"""
stage_pr_comments.py — stage every PR comment for the acceptance judge.

Reads the staged `pr_comments.json` artifact (the
`{ "review_comments": [...], "issue_comments": [...] }` shape written by
`fetch_pr_metadata.py`), keeps EVERY comment — AI-reviewer bots, other
bots, and humans alike — tags each with a source tool, and writes the
output for the merge-evaluation orchestrator's downstream ops.

Historically (as `filter_to_review_bots.py`) this script dropped everything
except the allow-listed AI reviewers, so only their comments received
`llm_verdict` rows. The post-merge judge now labels all comments so human
review comments (and other bots) get the same accepted/rejected signal.
The only entries dropped are malformed ones (non-objects, no author login).

Tool tag (author → tool):
    cursor[bot]                    → "cursor-bugbot"
    chatgpt-codex-connector[bot]   → "codex"
    faire-review[bot]              → "faire-review"
    claude[bot]                    → "claude"
    any other bot                  → "other-bot"
    any person                     → "human"
    local faire-review finding     → "faire-review-local" (from
                                     `--local-findings`, CREV-540)

Bot detection prefers the fetcher's `author_is_bot` flag (GraphQL
`author.__typename == "Bot"` / REST `user.type == "Bot"`), because GraphQL
returns GitHub App logins as bare slugs (`dependabot`, not
`dependabot[bot]`). When the flag is absent (older artifacts, SHA mode) it
falls back to the login shape: a `[bot]` / `-bot` suffix or a known
reviewer slug.

Two identity fields are emitted per comment:

  - `author` — the real login, canonicalized to `<slug>[bot]` for every
    bot. Used for clustering / the per-author concern split and shown to
    the judges. Never posted.
  - `source` — the value posted on the verdict row. Same as `author` for
    bots; the literal "human" for people, so the dashboard gets the
    human-vs-AI split without individual reviewers' GitHub names.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"comment_count": N,
     "by_tool": {"faire-review": 3, "human": 4, "other-bot": 1}}

Exit codes:
    0 — Success (including the zero-comments case).
    1 — Missing/malformed input file or write failure.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import re
import sys
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

# Mapping of known AI-reviewer bot logins (lowercased, stripped of `[bot]`
# suffix variants) to the canonical tool tag the verdict-row dashboard groups
# acceptance rate by.
KNOWN_REVIEW_BOTS: dict[str, str] = {
    "cursor": "cursor-bugbot",
    "chatgpt-codex-connector": "codex",
    "faire-review": "faire-review",
    "claude": "claude",
}

# Tool tags for authors outside the AI-reviewer allow-list. `tool` is a
# local grouping key (clustering, by_tool summary, prompt context) — the
# wire row carries the author login as `source` and PR Bot computes `is_ai`
# from it, so new tags here need no server-side change.
HUMAN_TOOL = "human"
OTHER_BOT_TOOL = "other-bot"
# Findings from local faire-review runs (CREV-540). Not a GitHub login: the
# finding was never a PR comment. Used as tool, author and posted `source`.
LOCAL_TOOL = "faire-review-local"

# `original_finding_id` is only carried for faire-review[bot]-authored
# comments; other bots don't emit faire-finding telemetry, so the
# verdict row can't be back-linked. Live comments written by
# post_github_comments.py carry `[//]: # (faire-review-finding-id: <uuid>)`;
# the legacy `<!-- faire-finding-id: <uuid> -->` form is also accepted.
_UUID_PATTERN = (
    r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
)
_FINDING_ID_PATTERN = re.compile(
    rf"(?:\[//\]:\s*#\s*\(\s*faire-review-finding-id:\s*(?P<trailer>{_UUID_PATTERN})\s*\)"
    rf"|<!--\s*faire-finding-id:\s*(?P<legacy>{_UUID_PATTERN})\s*-->)"
)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _normalize_login(author: Any) -> str | None:
    """Return the lowercased login with any trailing `[bot]` stripped.

    GitHub bot logins arrive as either `cursor[bot]` (REST/GraphQL `login`
    field for app installations) or, in rare cases, the bare app slug. The
    allow-list is keyed on the slug form so we accept both.
    """
    if not isinstance(author, str) or not author:
        return None
    lowered = author.lower()
    if lowered.endswith("[bot]"):
        lowered = lowered[: -len("[bot]")]
    return lowered


def _looks_like_bot_login(author: str) -> bool:
    """Login-shape fallback for bot detection when `author_is_bot` is absent.

    Mirrors `gate_eligible_comments.is_bot_login` (`[bot]` / `-bot` suffix)
    and additionally matches the allow-listed reviewer slugs, which GraphQL
    returns bare (`faire-review`, not `faire-review[bot]`).
    """
    lowered = author.lower()
    if lowered.endswith("[bot]") or lowered.endswith("-bot"):
        return True
    return _normalize_login(author) in KNOWN_REVIEW_BOTS


def _is_bot(comment: dict[str, Any], author: str) -> bool:
    """True when the comment's author is a bot.

    Prefers the fetcher's authoritative `author_is_bot` flag (GraphQL
    `__typename == "Bot"` / REST `user.type == "Bot"`); the login-shape
    heuristic is only a fallback for artifacts that predate the flag. A
    known reviewer slug always counts as a bot regardless of the flag.
    """
    if _normalize_login(author) in KNOWN_REVIEW_BOTS:
        return True
    flag = comment.get("author_is_bot")
    if isinstance(flag, bool):
        return flag
    return _looks_like_bot_login(author)


def _tool_for(author: str, *, is_bot: bool) -> str:
    login = _normalize_login(author)
    if login in KNOWN_REVIEW_BOTS:
        return KNOWN_REVIEW_BOTS[login]
    return OTHER_BOT_TOOL if is_bot else HUMAN_TOOL


def _canonical_author(author: str, *, is_bot: bool) -> str:
    """Return the stable login used as the clustering key (`author`).

    GitHub returns bot logins in two forms depending on which API produced
    the comment: GraphQL `reviewThreads.author.login` yields the bare slug
    (`cursor`), while REST yields the suffixed form (`cursor[bot]`).
    Persisting the raw value verbatim left the downstream `source` column
    fragmented (`faire-review` AND `faire-review[bot]` for one bot), which
    split the dashboard's per-tool GROUP BY. Every bot — allow-listed or
    not — therefore canonicalizes to `<slug>[bot]`. Humans keep their login
    verbatim (already stable across APIs).
    """
    if is_bot:
        return f"{_normalize_login(author)}[bot]"
    return author


def _source_for(canonical_author: str, *, is_bot: bool) -> str:
    """Return the value posted as the verdict row's `source`.

    Bots post their canonical login; people collapse to the literal
    "human" so the stream never carries an individual reviewer's name.
    """
    return canonical_author if is_bot else HUMAN_TOOL


def _extract_original_finding_id(body: Any, tool: str) -> str | None:
    """Return the embedded finding UUID from a faire-review comment body.

    Only faire-review[bot] comments carry the finding-id trailer; for other
    authors we never have a back-link to an existing finding row. When
    multiple markers appear (e.g. prose quoting an example), prefer the last
    one because post_github_comments.py appends its trailers at the end.
    """
    if tool != "faire-review":
        return None
    if not isinstance(body, str) or not body:
        return None
    matches = list(_FINDING_ID_PATTERN.finditer(body))
    if not matches:
        return None
    last = matches[-1]
    return last.group("trailer") or last.group("legacy")


def _read_input(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read comments file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Comments file is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"Comments file root must be a JSON object: {path}")
    return payload


def _read_pr_author(path: Path | None) -> str | None:
    """Return the PR author's login from pr_summary.json, or None.

    Optional input: SHA-mode runs and older artifacts may lack it. Missing
    or malformed summaries degrade to "unknown author" rather than failing
    the run — `is_pr_author` is judge context, not a correctness gate.
    """
    if path is None:
        return None
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        logger.warning("PR summary unusable (%s); is_pr_author will be false", err)
        return None
    if not isinstance(payload, dict):
        return None
    author = payload.get("author")
    return author if isinstance(author, str) and author else None


def _same_login(a: str | None, b: str | None) -> bool:
    return a is not None and b is not None and a.lower() == b.lower()


def stage_comments(
    payload: dict[str, Any], *, pr_author: str | None = None
) -> list[dict[str, Any]]:
    """Return every usable comment, tagged with its source tool.

    Each output entry is a flat dict with these fields:

      - `id`                       — GitHub comment id (databaseId for
                                     review comments, REST id for issue
                                     comments). Integer or None.
      - `tool`                     — KNOWN_REVIEW_BOTS tag for allow-listed
                                     AI reviewers, `"other-bot"` for any
                                     other bot, `"human"` otherwise.
      - `author`                   — real login, canonical `<slug>[bot]` for
                                     every bot. Clustering key; never posted.
      - `source`                   — value posted as the verdict row's
                                     `source`: the canonical bot login, or
                                     the literal "human" for people.
      - `is_bot`                   — True for any bot author (fetcher flag
                                     `author_is_bot`, else login shape).
      - `is_pr_author`             — True when the comment was written by
                                     the PR author (needs `pr_author`).
      - `pr_author`                — the PR author's login (or None), so
                                     the judge prompts can name whose
                                     replies count as acceptance.
      - `in_reply_to_id`           — id of the review comment this one
                                     replies to; None for thread roots and
                                     issue comments.
      - `body`                     — comment markdown body.
      - `path`                     — file path for inline review comments;
                                     `None` for general issue comments.
      - `line`                     — anchor line for inline review comments
                                     (`line` or `original_line`); `None` for
                                     general issue comments.
      - `outdated`                 — `True` for review comments whose anchor
                                     has moved/been removed; always `False`
                                     for issue comments.
      - `subject_type`             — `"line"`, `"file"`, or `None` for issue
                                     comments.
      - `original_finding_id`      — embedded faire-finding-id when the
                                     comment is from `faire-review[bot]` and
                                     the body carries the embed; `None`
                                     otherwise.

    Only entries that are not JSON objects or have no usable author login
    are dropped.
    """
    review_comments_raw = payload.get("review_comments") or []
    issue_comments_raw = payload.get("issue_comments") or []
    if not isinstance(review_comments_raw, list):
        raise ValueError("`review_comments` must be a list")
    if not isinstance(issue_comments_raw, list):
        raise ValueError("`issue_comments` must be a list")

    staged: list[dict[str, Any]] = []

    def _common(comment: dict[str, Any], body: str) -> dict[str, Any] | None:
        raw_author = comment.get("author")
        if not isinstance(raw_author, str) or not raw_author:
            return None
        is_bot = _is_bot(comment, raw_author)
        tool = _tool_for(raw_author, is_bot=is_bot)
        author = _canonical_author(raw_author, is_bot=is_bot)
        return {
            "id": comment.get("id"),
            "tool": tool,
            "author": author,
            "source": _source_for(author, is_bot=is_bot),
            "is_bot": is_bot,
            "is_pr_author": _same_login(raw_author, pr_author),
            "pr_author": pr_author,
            "body": body,
            "original_finding_id": _extract_original_finding_id(body, tool),
        }

    for comment in review_comments_raw:
        if not isinstance(comment, dict):
            continue
        body = comment.get("body") or ""
        common = _common(comment, body)
        if common is None:
            continue
        line = comment.get("line")
        if line is None:
            line = comment.get("original_line")
        staged.append(
            {
                **common,
                "in_reply_to_id": comment.get("in_reply_to_id"),
                "path": comment.get("path"),
                "line": line,
                "outdated": bool(comment.get("outdated", False)),
                "subject_type": comment.get("subject_type"),
            }
        )

    for comment in issue_comments_raw:
        if not isinstance(comment, dict):
            continue
        body = comment.get("body") or ""
        common = _common(comment, body)
        if common is None:
            continue
        staged.append(
            {
                **common,
                "in_reply_to_id": None,
                "path": None,
                "line": None,
                "outdated": False,
                "subject_type": None,
            }
        )

    return staged


def _read_local_findings(path: Path | None) -> dict[str, Any]:
    """Return local_findings.json, or an empty payload when it is unusable.

    Optional input: SHA-mode runs have no lookup, and fetch_local_findings
    is fail-open. A missing or bad file must never change how the PR's
    comments are staged.
    """
    if path is None or not path.exists():
        return {}
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        logger.warning("Local findings unusable (%s); staging none", err)
        return {}
    return payload if isinstance(payload, dict) else {}


def _int_or_none(value: Any) -> int | None:
    return value if isinstance(value, int) and not isinstance(value, bool) else None


def stage_local_findings(
    payload: dict[str, Any], *, pr_author: str | None = None
) -> list[dict[str, Any]]:
    """Stage local faire-review findings (CREV-540) in the comment shape.

    Each finding of each run in local_findings.json becomes one entry with
    tool, author and source `faire-review-local`. One shared author keeps
    them out of every other author's clusters and lets the cluster step
    merge the same concern across several local runs.

    Only findings with `posted: true` are staged: those are the ones the
    local run showed the developer. Filtered findings were never seen, so
    there is nothing to accept — the same rule CI follows, where only posted
    comments get a verdict.

    Extra fields on top of the comment shape:

      - `finding_id`            — verdict join key (no comment URL exists).
      - `start_line`/`end_line` — the finding's range on the LOCAL snapshot,
                                  which may not match the merged code.
      - `local_run_id`, `local_run_created_at`, `local_match` (`sha` or
        `branch`) — provenance; `local_run_created_at` picks the newest
        finding as a concern's representative.
    """
    runs = payload.get("runs")
    if not isinstance(runs, list):
        return []
    staged: list[dict[str, Any]] = []
    for run in runs:
        if not isinstance(run, dict):
            continue
        findings = run.get("findings")
        if not isinstance(findings, list):
            continue
        for finding in findings:
            if not isinstance(finding, dict) or finding.get("posted") is not True:
                continue
            finding_id = finding.get("finding_id")
            body = finding.get("comment")
            if not isinstance(finding_id, str) or not finding_id:
                continue
            if not isinstance(body, str) or not body.strip():
                continue
            path = finding.get("path")
            start_line = _int_or_none(finding.get("start_line"))
            end_line = _int_or_none(finding.get("end_line"))
            staged.append(
                {
                    "id": None,
                    "tool": LOCAL_TOOL,
                    "author": LOCAL_TOOL,
                    "source": LOCAL_TOOL,
                    "is_bot": True,
                    "is_pr_author": False,
                    "pr_author": pr_author,
                    "body": body,
                    "original_finding_id": finding_id,
                    "finding_id": finding_id,
                    "in_reply_to_id": None,
                    "path": path if isinstance(path, str) and path else None,
                    "line": start_line if start_line is not None else end_line,
                    "start_line": start_line,
                    "end_line": end_line,
                    "outdated": False,
                    "subject_type": None,
                    "local_run_id": run.get("run_id"),
                    "local_run_created_at": run.get("created_at"),
                    "local_match": run.get("match"),
                }
            )
    return staged


def _by_tool_summary(comments: list[dict[str, Any]]) -> dict[str, int]:
    counts: dict[str, int] = {}
    for comment in comments:
        counts[comment["tool"]] = counts.get(comment["tool"], 0) + 1
    return counts


def _write_output(path: Path, comments: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"comments": comments}, indent=2) + "\n", encoding="utf-8"
    )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--comments-in",
        required=True,
        type=Path,
        help="Path to pr_comments.json (review_comments + issue_comments).",
    )
    parser.add_argument(
        "--comments-out",
        required=True,
        type=Path,
        help="Path to write the tool-tagged comments JSON.",
    )
    parser.add_argument(
        "--pr-summary",
        default=None,
        type=Path,
        help=(
            "Optional path to pr_summary.json; its `author` marks comments "
            "written by the PR author (`is_pr_author`)."
        ),
    )
    parser.add_argument(
        "--local-findings",
        default=None,
        type=Path,
        help=(
            "Optional path to local_findings.json (fetch_local_findings.py). "
            "Its posted findings are appended with tool `faire-review-local`."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        payload = _read_input(args.comments_in)
        pr_author = _read_pr_author(args.pr_summary)
        staged = stage_comments(payload, pr_author=pr_author)
        # Appended after the comments so every comment keeps the idx it had
        # before local findings existed.
        staged += stage_local_findings(
            _read_local_findings(args.local_findings), pr_author=pr_author
        )
        _write_output(args.comments_out, staged)
    except (OSError, ValueError) as err:
        logger.error(str(err))
        return 1

    summary = {
        "comment_count": len(staged),
        "by_tool": _by_tool_summary(staged),
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
