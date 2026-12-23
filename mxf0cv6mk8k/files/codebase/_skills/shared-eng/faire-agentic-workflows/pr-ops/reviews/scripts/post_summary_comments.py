#!/usr/bin/env python3
"""post_summary_comments.py — keep one top-level summary comment per skill on a PR.

Skills with `include_summary: true` may emit a top-level `summary` (collected
by `collect_summaries.py` into `summaries/summaries.json`). A summary is a
PR-level issue comment, not a finding, and it is NOT subject to the findings
quality gates.

Each skill keeps ONE summary comment on the PR, found by the hidden per-skill
marker trailer (see `summaries_artifact`):

  - no comment yet          → post one
  - summary text changed    → edit the existing comment in place
  - summary text unchanged  → leave it untouched
  - skill emitted no summary this round → leave its comment untouched

A summary made only of hidden `[//]: # (...)` lines has nothing to show, and a
skill with `hidden: true` never shows one, so both are skipped here; `post_github_comments.py` / `approve_pr.py` fold it into the
round's review body instead (see `summaries_artifact.split_summaries`).

The post/edit/skip decision and the comment format live in
`summaries_artifact.plan_summary_comment`; this script only does the GitHub
calls.

Before this, each round folded the summaries into that round's findings or
APPROVE review body (CREL-423), so every new commit re-posted the full summary
in a new review. `fetch_pr_metadata.py` now hands each skill its current
comment text, and the `perform_reviews` prompt tells it to return the merged,
complete summary (or nothing when nothing changed), so the edit adds only new
content.

Run modes:
  - `production` and `swarm` — post to GitHub.
  - `shadow` and `local` — no-op (exit 0).

A benign HTTP 422 from GitHub is logged and treated as a soft no-op so it never
reds the build. A 404 on PATCH (the comment was deleted between read and write)
falls back to posting a fresh comment. Any other non-2xx status raises.

JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"run_mode": "production", "posted": N, "updated": M, "unchanged": K,
     "skipped": false,
     "comments": [{"skill_id": "...", "comment_url": "https://...",
                   "action": "posted" | "updated" | "unchanged"}]}

`comments` has one entry per summary comment handled this run, so telemetry
can tie a comment URL to the run that wrote it (a summary comment has no
finding id). A comment whose write was a soft 422 has no entry, and
`comment_url` is left out when GitHub returned none.

Exit codes:
    0 — Comments upserted, soft 422 no-op, non-posting run mode (no-op), or
        there were no summaries to post.
    1 — Missing config, malformed inputs, head_sha resolution failed, network
        error, or non-422/404 HTTP error from GitHub.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Literal, Required, TypedDict

from skill_owner import (
    load_hidden_skills,
    load_product_areas,
    lookup_product_area,
)
from summaries_artifact import (
    SummaryCommentPlan,
    plan_summary_comment,
    read_summaries_strict,
    split_summaries,
)

logger = logging.getLogger(__name__)

GITHUB_API_BASE = "https://api.github.com"
HTTP_TIMEOUT_SECONDS = 30
GH_PAGE_SIZE = 100

RunMode = Literal["local", "shadow", "production", "swarm"]
SummaryCommentAction = Literal["posted", "updated", "unchanged", "none"]


class SummaryCommentRecord(TypedDict, total=False):
    skill_id: Required[str]
    comment_url: str
    action: Required[Literal["posted", "updated", "unchanged"]]


class PostSummary(TypedDict):
    run_mode: RunMode
    posted: int
    updated: int
    unchanged: int
    skipped: bool
    comments: list[SummaryCommentRecord]


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _resolve_head_sha(pr_summary_path: Path) -> str:
    try:
        payload = json.loads(pr_summary_path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR summary file: {pr_summary_path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(
            f"PR summary file is not valid JSON: {pr_summary_path}"
        ) from err

    if not isinstance(payload, dict):
        raise ValueError(f"PR summary root must be a JSON object: {pr_summary_path}")
    head_sha = payload.get("head_sha")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"PR summary missing non-empty `head_sha`: {pr_summary_path}")
    return head_sha


def _gh_request(
    *,
    method: str,
    endpoint: str,
    token: str,
    body: dict[str, Any] | None,
) -> tuple[int, bytes]:
    """Issue a GitHub API request and return (status_code, response_body).

    Captures HTTPError responses without raising so callers can distinguish
    expected 422s / 404s from other failures.
    """
    request = urllib.request.Request(
        GITHUB_API_BASE + endpoint,
        data=json.dumps(body).encode("utf-8") if body is not None else None,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "Content-Type": "application/json",
        },
        method=method,
    )
    try:
        with urllib.request.urlopen(  # nosec B310
            request, timeout=HTTP_TIMEOUT_SECONDS
        ) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as err:
        return err.code, err.read()


def _gh_get_paginated(*, endpoint: str, token: str) -> list[dict[str, Any]]:
    """GET a GitHub list endpoint, walking pages until one comes back short."""
    items: list[dict[str, Any]] = []
    page = 1
    while True:
        sep = "&" if "?" in endpoint else "?"
        paged = f"{endpoint}{sep}per_page={GH_PAGE_SIZE}&page={page}"
        status, body = _gh_request(method="GET", endpoint=paged, token=token, body=None)
        if not 200 <= status < 300:
            raise RuntimeError(
                f"GitHub returned HTTP {status} for {paged}: "
                f"{body.decode('utf-8', errors='replace')[:500]}"
            )
        batch = json.loads(body)
        if not isinstance(batch, list):
            raise ValueError(f"Expected a JSON array from {paged}")
        items.extend(item for item in batch if isinstance(item, dict))
        if len(batch) < GH_PAGE_SIZE:
            return items
        page += 1


def post_summaries(
    *,
    summaries: list[dict[str, str]],
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    product_areas: dict[str, str] | None = None,
) -> tuple[dict[str, int], list[SummaryCommentRecord]]:
    """Upsert one PR-level comment per skill summary.

    Fetches the PR's issue comments once, then for each summary posts a fresh
    comment, edits the existing one in place, or leaves it untouched. Returns
    counts keyed `posted`/`updated`/`unchanged` and one record per handled
    comment (a benign 422 no-op is neither counted nor recorded).
    """
    owners = product_areas or {}
    issue_comments = _gh_get_paginated(
        endpoint=f"/repos/{owner}/{repo}/issues/{pr_number}/comments", token=token
    )
    counts = {"posted": 0, "updated": 0, "unchanged": 0}
    records: list[SummaryCommentRecord] = []
    for entry in summaries:
        plan = plan_summary_comment(
            issue_comments,
            skill_id=entry["skill_id"],
            summary=entry["summary"],
            head_sha=head_sha,
            product_area=lookup_product_area(entry["skill_id"], owners),
        )
        action, comment_url = _apply_plan(
            plan, owner=owner, repo=repo, pr_number=pr_number, token=token
        )
        if action == "none":
            continue
        counts[action] += 1
        record: SummaryCommentRecord = {"skill_id": entry["skill_id"], "action": action}
        if comment_url is not None:
            record["comment_url"] = comment_url
        records.append(record)
    return counts, records


def _html_url(response_body: bytes) -> str | None:
    """`html_url` of the comment in a POST/PATCH response, or None."""
    try:
        payload = json.loads(response_body)
    except ValueError:  # also UnicodeDecodeError: the write already succeeded
        payload = None
    url = payload.get("html_url") if isinstance(payload, dict) else None
    if isinstance(url, str) and url:
        return url
    logger.warning("summary-comment response has no `html_url`; recording no URL")
    return None


def _apply_plan(
    plan: SummaryCommentPlan,
    *,
    owner: str,
    repo: str,
    pr_number: int,
    token: str,
) -> tuple[SummaryCommentAction, str | None]:
    """Run `plan`; returns the action taken and the comment's `html_url`."""
    if plan.action == "skip" or plan.body is None:
        return "unchanged", plan.html_url
    if plan.action == "post" or plan.comment_id is None:
        return _post_summary_comment(
            owner=owner, repo=repo, pr_number=pr_number, body=plan.body, token=token
        )
    return _patch_summary_comment(
        owner=owner,
        repo=repo,
        comment_id=plan.comment_id,
        body=plan.body,
        token=token,
        fallback_pr_number=pr_number,
    )


def _post_summary_comment(
    *, owner: str, repo: str, pr_number: int, body: str, token: str
) -> tuple[SummaryCommentAction, str | None]:
    endpoint = f"/repos/{owner}/{repo}/issues/{pr_number}/comments"
    status, response_body = _gh_request(
        method="POST", endpoint=endpoint, token=token, body={"body": body}
    )
    if 200 <= status < 300:
        return "posted", _html_url(response_body)
    if status == 422:
        logger.warning(
            "summary-comment POST returned HTTP 422 (treating as benign no-op); "
            "GitHub said: %s",
            response_body.decode("utf-8", errors="replace")[:500],
        )
        return "none", None
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def _patch_summary_comment(
    *,
    owner: str,
    repo: str,
    comment_id: int,
    body: str,
    token: str,
    fallback_pr_number: int,
) -> tuple[SummaryCommentAction, str | None]:
    endpoint = f"/repos/{owner}/{repo}/issues/comments/{comment_id}"
    status, response_body = _gh_request(
        method="PATCH", endpoint=endpoint, token=token, body={"body": body}
    )
    if 200 <= status < 300:
        return "updated", _html_url(response_body)
    if status == 404:
        # The comment was deleted between our read and this write — post anew.
        logger.info(
            "summary comment %d not found on PATCH; posting a fresh one", comment_id
        )
        return _post_summary_comment(
            owner=owner,
            repo=repo,
            pr_number=fallback_pr_number,
            body=body,
            token=token,
        )
    if status == 422:
        logger.warning(
            "summary-comment PATCH returned HTTP 422 (treating as benign no-op); "
            "GitHub said: %s",
            response_body.decode("utf-8", errors="replace")[:500],
        )
        return "none", None
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--summaries",
        required=True,
        type=Path,
        help=(
            "Path to summaries/summaries.json (from collect_summaries.py). A "
            "missing file means no summaries this round. Hidden-only summaries "
            "are skipped."
        ),
    )
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help="Path to pr_summary.json (used to resolve head_sha).",
    )
    parser.add_argument("--repo", required=True, help="Repository name.")
    parser.add_argument(
        "--pr-number",
        required=True,
        type=_positive_int,
        help="Pull request number.",
    )
    parser.add_argument(
        "--run-mode",
        choices=("local", "shadow", "production", "swarm"),
        required=True,
        help="Only `production` and `swarm` post to GitHub. Other modes are no-ops.",
    )
    parser.add_argument(
        "--owner",
        default=None,
        help="Repository owner (org). Defaults to GITHUB_REPOSITORY_OWNER env "
        "var, then `Faire`.",
    )
    parser.add_argument(
        "--skills-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to selected_skills_with_review_sets.json (or "
            "selected_skills_merged.json). Used to resolve each skill's "
            "metadata.product_area onto the summary attribution line."
        ),
    )
    return parser.parse_args(argv)


def _emit(summary: PostSummary) -> None:
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")


def _emit_skipped(run_mode: RunMode) -> None:
    _emit(
        {
            "run_mode": run_mode,
            "posted": 0,
            "updated": 0,
            "unchanged": 0,
            "skipped": True,
            "comments": [],
        }
    )


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    run_mode: RunMode = args.run_mode
    if run_mode not in ("production", "swarm"):
        logger.info(
            "skipping summary posting; run-mode=%s (only `production` and "
            "`swarm` post)",
            run_mode,
        )
        _emit_skipped(run_mode)
        return 0

    try:
        summaries, _for_review_body = split_summaries(
            read_summaries_strict(args.summaries) if args.summaries.is_file() else [],
            load_hidden_skills(args.skills_path),
        )
        if not summaries:
            logger.info("no summaries to post; skipping GitHub posting")
            _emit_skipped(run_mode)
            return 0

        token = os.environ.get("GH_TOKEN")
        if not token:
            logger.error(
                "Missing GH_TOKEN env var (faire-review App installation token)"
            )
            return 1
        owner = args.owner or os.environ.get("GITHUB_REPOSITORY_OWNER") or "Faire"
        head_sha = _resolve_head_sha(args.pr_summary)

        counts, comments = post_summaries(
            summaries=summaries,
            owner=owner,
            repo=args.repo,
            pr_number=args.pr_number,
            head_sha=head_sha,
            token=token,
            product_areas=load_product_areas(args.skills_path),
        )
    except (
        OSError,
        ValueError,
        RuntimeError,
        urllib.error.URLError,
    ) as err:
        logger.error(str(err))
        return 1

    _emit(
        {
            "run_mode": run_mode,
            "posted": counts["posted"],
            "updated": counts["updated"],
            "unchanged": counts["unchanged"],
            "skipped": False,
            "comments": comments,
        }
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
