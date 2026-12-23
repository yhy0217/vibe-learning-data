#!/usr/bin/env python3
"""approve_pr.py — approve a PR when Faire Review produced zero findings.

This is the deterministic, positive-signal counterpart to
`post_github_comments.py`. The two are mutually exclusive by construction:

  - `post_github_comments.py` acts when `conflict/surviving_findings.json`
    has findings (posts them as a single COMMENT review).
  - `approve_pr.py` (this script) acts when that same file is empty
    (submits an APPROVE review).

Both run in `production` and `swarm` modes gated on the PR number; the actual
decision is made here deterministically by reading the final
`conflict/surviving_findings.json` artifact — no LLM is involved.

Approval is additionally gated on `comments/unresolved_comments.json`
(produced by the `check_unresolved_comments` LLM stage). That file lists
existing PR comments (faire-review's own prior comments, another AI reviewer's,
or a human's) judged to be unresolved actionable concerns the current code still
does not address. When it is non-empty, approval is withheld: an already-flagged
concern remains open, regardless of whether this run reproduced it. Like the
surviving-findings check, this reads the canonical artifact rather than trusting
an LLM-reported count.

Before withholding, entries are cross-checked against `pr_comments.json`:
review comments on GitHub-resolved threads or dismissed by the PR author's
THUMBS_DOWN (`author_thumbs_down`) are dropped so a stale LLM judgment cannot
block approval over an already-closed Codex/human thread (CREV-133). Anything
the PR author wrote is dropped for the same reason (CREV-377): an author
narrating their own PR is not a reviewer-raised concern, and their replies are
resolution context the gate stage reads but must never report as unresolved.

Reads `conflict/surviving_findings.json`, `comments/unresolved_comments.json`,
`pr_comments.json`, and `pr_summary.json` (for head_sha), then submits an
approving review via `POST /repos/<owner>/<repo>/pulls/<pr>/reviews`
(event=APPROVE) when there are no surviving findings and no unresolved
existing comments.

Optionally reads `summaries/summaries.json` (from `collect_summaries.py`) and
folds its hidden-only skill `summary` strings (search markers made only of
`[//]: # (...)` lines) into whichever review/comment this run posts, via
`resolve_summaries_block` (CREL-423) — the APPROVE body on a clean diff, or
the withheld-approval comment when there are unresolved existing comments.
Visible summaries are not posted here: `post_summary_comments.py` keeps one
comment per skill and edits it in place.

Run modes:
  - `production` and `swarm` — approve on GitHub when there are no findings
    and no unresolved external-comment dedups.
  - `shadow` and `local` — no-op (exit 0).

Non-empty findings: no APPROVE review is submitted (`post_github_comments.py`
owns posting the inline COMMENT review). GitHub's review decision is per
reviewer identity, not per commit: a later COMMENT review does **not** replace
an earlier APPROVE, so an approval on a previous head would still count toward
merge-readiness. Before skipping, this step therefore dismisses every still-live
faire-review APPROVE on the PR (any commit SHA). Without that, a clean-diff
approval followed by a new commit that produces findings would leave the PR
mergeable while outstanding review comments sit on the latest head.

Skills that did not finish (`--failed-skills` > 0): handled like non-empty
findings. `perform_reviews` uses `on_error: continue`, so a skill that failed
or timed out leaves no findings file and the merged list can be empty even
though the code was not fully reviewed. Approving then would be a green signal
for a review that did not happen, so the step skips the APPROVE and dismisses
any live faire-review approval.

Shadow skills (`enforcement: shadow` in `metadata.subject-reviewer`, stamped
on the `--skills-path` manifest): their findings never affect approval and
are ignored here. Without the manifest every skill counts as `gate`. A failed
shadow skill still withholds approval like any other failed skill (see
`--failed-skills`): the runner reports failures only as a count, so a shadow
failure can't be told apart from a gate one.

Unresolved existing comments (with empty surviving findings): approval is
withheld and a new PR issue comment is posted explaining why ("no new findings
of my own, but address the existing comments") and linking each unresolved
comment. Every withholding run posts its own comment, naming the reviewed head
SHA; earlier ones are never edited, so a re-run is always visible at the bottom
of the PR timeline. Exit 0 either way.

Before posting that comment, `dismiss_live_self_approval` withdraws every
still-live faire-review APPROVE on the PR (`state == APPROVED`, not already
dismissed), including approvals on an older commit. A same-head re-request can
approve, then — with no new commit — a later run decides to withhold (a new
actionable comment appeared, or a resolved one reopened); a new commit can
likewise turn a prior approval stale. The fresh issue comment (or a later
COMMENT review) alone does not touch GitHub's merge-readiness state, which
still counts the stale APPROVE for this reviewer identity until it is dismissed.

A benign HTTP 422 from GitHub (e.g. it refuses to let the reviewer identity
approve, or an equivalent approval already exists) is logged and treated as a
soft no-op so it never reds the build. Any other non-2xx status raises.

Approving is idempotent per head SHA: when faire-review already has a live
APPROVE review at the current head, the POST is skipped (`already_approved`).
This step runs on same-head requests too, and GitHub records a repeat approval
from the same reviewer as another review event, so without the check a
duplicate build would add a timeline entry without changing merge-readiness.

JSON summary is printed to stdout for orchestrator `outputs:` wiring:

    {"run_mode": "production", "approved": true, "skipped": false,
     "blocked_external_unresolved": false, "blocked_comment_action": "none",
     "dismissed_approval": false, "already_approved": false}

Exit codes:
    0 — Approval submitted, soft 422 no-op, non-production run mode (no-op),
        or surviving findings were present (no-op).
    1 — Missing config, malformed inputs, head_sha resolution failed,
        network error, or non-422 HTTP error from GitHub.
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import datetime
import json
import logging
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Literal, TypedDict

from comment_signature import canonical_unsigned, is_trusted_body, maybe_sign
from gate_eligible_comments import (
    drop_ineligible_unresolved,
    is_faire_review_login,
    merge_untrusted_faire_review_findings,
)
from skill_owner import load_shadow_skills, split_shadow_findings
from summaries_artifact import resolve_summaries_block

logger = logging.getLogger(__name__)

GITHUB_API_BASE = "https://api.github.com"
HTTP_TIMEOUT_SECONDS = 30
GH_PAGE_SIZE = 100
# GitHub allows an empty `body` on APPROVE reviews, but a short attribution
# line makes the approval legible on the PR and matches the COMMENT review's
# bot attribution (see post_github_comments.BULK_REVIEW_BODY).
APPROVAL_BODY = "🤖 *Faire Review (AI) — no findings on the reviewed diff. Approving.*"
# Live-self-approval matching uses `is_faire_review_login` (REST
# `faire-review[bot]` and GraphQL slug `faire-review`). Dismissal is a
# destructive write, so it requires that App identity rather than "any bot"
# plus the public APPROVAL_BODY string.


def is_approval_review_body(body: object) -> bool:
    """True when ``body`` is a trusted Faire Review APPROVE-review attribution.

    Matches when the unsigned body is exactly `APPROVAL_BODY` (no skill
    summaries this run) or starts with `APPROVAL_BODY` followed by a
    `render_summaries_block` section (CREL-423) — a prefix match rather than
    equality, since the summaries section varies with whatever skills ran.
    When `FAIRE_REVIEW_COMMENT_HMAC_SECRET` is set, also requires a valid HMAC
    trailer (CREV-223); the public string alone is not enough to identify our
    approval once the secret is configured.
    """
    if not isinstance(body, str) or not body:
        return False
    canonical = canonical_unsigned(body)
    if canonical != APPROVAL_BODY and not canonical.startswith(APPROVAL_BODY + "\n"):
        return False
    return is_trusted_body(body)


# Hidden marker trailer that identifies faire-review's own
# "withholding approval for unresolved external comments" comment. Distinct
# from post_github_comments' per-finding `faire-review-bot` trailer so a search
# for this string never collides with inline finding comments.
BLOCKED_EXTERNAL_MARKER = "[//]: # (faire-review-blocked-external)"

# Hidden marker that records, in machine-readable form, the head SHA this
# withhold was computed against. A withhold posts no review event (and so no
# `commit_id`), so this is the only durable record of the SHA faire-review last
# looked at on a withhold round. `fetch_pr_metadata` reads it to anchor the next
# run's incremental review even when the prior round only withheld.
REVIEWED_SHA_MARKER_PREFIX = "[//]: # (faire-review-reviewed-sha: "


def reviewed_sha_marker(head_sha: str) -> str:
    return f"{REVIEWED_SHA_MARKER_PREFIX}{head_sha})"


def parse_reviewed_sha_marker(body: str) -> str | None:
    """Return the full SHA recorded by `reviewed_sha_marker`, or None."""
    for line in body.splitlines():
        stripped = line.strip()
        if stripped.startswith(REVIEWED_SHA_MARKER_PREFIX) and stripped.endswith(")"):
            sha = stripped[len(REVIEWED_SHA_MARKER_PREFIX) : -1].strip()
            if sha:
                return sha
    return None


def _comment_sort_key(comment: dict[str, Any]) -> tuple[int, int, str]:
    """Stable ordering key for unresolved comments.

    Sorts by integer comment id when present (the common case), falling back to
    the comment url for entries without a usable id.
    """
    cid = comment.get("comment_id")
    try:
        return (0, int(cid), "")
    except (TypeError, ValueError):
        return (1, 0, str(comment.get("url") or ""))


def _comment_label(comment: dict[str, Any]) -> str:
    path = comment.get("path")
    if isinstance(path, str) and path:
        line = comment.get("line")
        return f"{path}:{line}" if isinstance(line, int) else path
    return "general comment"


def _format_unresolved_line(comment: dict[str, Any]) -> str:
    """Render one unresolved comment as a Markdown bullet: link — reason."""
    label = _comment_label(comment)
    url = comment.get("url")
    link = f"[{label}]({url})" if isinstance(url, str) and url else label
    reason = comment.get("reason") or "still unaddressed"
    return f"- {link} — {reason}"


def _blocked_external_body(
    head_sha: str,
    unresolved_comments: list[dict[str, Any]],
    summaries_block: str = "",
) -> str:
    """Body for the withheld-approval comment: names the reviewed head SHA and
    links each unresolved comment.

    `summaries_block` (CREL-423) is folded in here too: this withhold comment
    is the only PR-visible artifact this run posts when approval is withheld,
    so it is where any skill summaries must land rather than being silently
    dropped.
    """
    short_sha = head_sha[:12]
    bullets = "\n".join(
        _format_unresolved_line(c)
        for c in sorted(unresolved_comments, key=_comment_sort_key)
    )
    return maybe_sign(
        f"🤖 *Faire Review (AI)* — no new findings of my own as of "
        f"`{short_sha}`, but I'm not approving yet: there are existing review "
        "comments on this PR that still need to be addressed:\n"
        "\n"
        f"{bullets}\n"
        "\n"
        "I'll approve on a later run once they're resolved and the diff is "
        "clean.\n"
        f"{summaries_block}\n"
        "\n"
        "[//]: # (faire-review-bot)\n"
        f"{BLOCKED_EXTERNAL_MARKER}\n"
        f"{reviewed_sha_marker(head_sha)}\n"
    )


RunMode = Literal["local", "shadow", "production", "swarm"]
BlockedCommentAction = Literal["none", "posted"]


class ApproveSummary(TypedDict):
    run_mode: RunMode
    approved: bool
    skipped: bool
    blocked_external_unresolved: bool
    blocked_comment_action: BlockedCommentAction
    dismissed_approval: bool
    already_approved: bool


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _read_findings(path: Path) -> list[dict[str, Any]]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read findings file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Findings file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Findings file root must be a JSON object: {path}")

    findings = payload.get("findings")
    if not isinstance(findings, list):
        raise ValueError(f"Findings file must contain a `findings` array: {path}")

    normalized: list[dict[str, Any]] = []
    for idx, finding in enumerate(findings):
        if not isinstance(finding, dict):
            raise ValueError(f"Finding at index {idx} must be a JSON object: {path}")
        normalized.append(finding)
    return normalized


def _read_unresolved_comments(path: Path) -> list[dict[str, Any]]:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read unresolved comments file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"Unresolved comments file is not valid JSON: {path}") from err

    if not isinstance(payload, dict):
        raise ValueError(f"Unresolved comments file root must be a JSON object: {path}")

    comments = payload.get("comments")
    if not isinstance(comments, list):
        raise ValueError(
            f"Unresolved comments file must contain a `comments` array: {path}"
        )

    normalized: list[dict[str, Any]] = []
    for idx, comment in enumerate(comments):
        if not isinstance(comment, dict):
            raise ValueError(f"Comment at index {idx} must be a JSON object: {path}")
        normalized.append(comment)
    return normalized


def _read_pr_comments(path: Path) -> dict[str, Any]:
    """Load staged `pr_comments.json` for CREV-133 gate eligibility filtering."""
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except OSError as err:
        raise ValueError(f"Failed to read PR comments file: {path}") from err
    except json.JSONDecodeError as err:
        raise ValueError(f"PR comments file is not valid JSON: {path}") from err
    if not isinstance(payload, dict):
        raise ValueError(f"PR comments file root must be a JSON object: {path}")
    return payload


def _read_pr_summary(pr_summary_path: Path) -> dict[str, Any]:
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
    return payload


def _resolve_head_sha(pr_summary_path: Path) -> str:
    head_sha = _read_pr_summary(pr_summary_path).get("head_sha")
    if not isinstance(head_sha, str) or not head_sha:
        raise ValueError(f"PR summary missing non-empty `head_sha`: {pr_summary_path}")
    return head_sha


def _resolve_pr_author(pr_summary_path: Path) -> str | None:
    """PR author login from `pr_summary.json`, or None when absent.

    Absence is tolerated (older/partial summaries): the CREV-377 PR-author
    filter then simply drops nothing, matching prior behavior.
    """
    author = _read_pr_summary(pr_summary_path).get("author")
    return author if isinstance(author, str) and author else None


def _gh_request(
    *,
    method: str,
    endpoint: str,
    token: str,
    body: dict[str, Any] | None,
) -> tuple[int, bytes]:
    """Issue a GitHub API request and return (status_code, response_body).

    Captures HTTPError responses without raising so callers can distinguish
    expected 422s (benign approval rejection) from other failures.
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


def approve_pr(
    *,
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    summaries_block: str = "",
) -> bool:
    """Submit an APPROVE review for the PR.

    Returns True when GitHub accepted the approval. A benign HTTP 422
    (GitHub refuses to let this identity approve, or an equivalent approval
    already exists) is logged and returns False so the build stays green.
    Any other non-2xx status raises.

    `summaries_block` (CREL-423) folds any skill summaries into the approval
    body — this is the only PR-visible artifact posted on a clean, approving
    run, so it's where they must land.
    """
    endpoint = f"/repos/{owner}/{repo}/pulls/{pr_number}/reviews"
    body = {
        "commit_id": head_sha,
        "event": "APPROVE",
        "body": maybe_sign(APPROVAL_BODY + summaries_block),
    }
    status, response_body = _gh_request(
        method="POST", endpoint=endpoint, token=token, body=body
    )
    if 200 <= status < 300:
        return True
    if status == 422:
        logger.warning(
            "approval POST returned HTTP 422 (treating as benign no-op); "
            "GitHub said: %s",
            response_body.decode("utf-8", errors="replace")[:500],
        )
        return False
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def _gh_get_paginated(*, endpoint: str, token: str) -> list[dict[str, Any]]:
    """GET a GitHub list endpoint, walking pages until one comes back short.

    `endpoint` is a path with no query string (e.g.
    `/repos/Faire/backend/pulls/123/reviews`). Pages are fetched at
    `GH_PAGE_SIZE` until GitHub returns fewer items than a full page, which
    covers long-lived PRs with many reviews/comments. Non-2xx responses raise.
    """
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


def _parse_iso8601(value: Any) -> datetime.datetime | None:
    """Parse a GitHub ISO-8601 timestamp (e.g. `2026-06-17T17:54:54Z`)."""
    if not isinstance(value, str) or not value:
        return None
    try:
        return datetime.datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None


def _is_live_self_approval(
    review: dict[str, Any], *, require_trusted_body: bool = False
) -> bool:
    """True when `review` is a still-live faire-review APPROVE.

    `state` becomes `DISMISSED` after a dismissal, so `APPROVED` already
    excludes one already handled. This also requires the Faire Review App
    login. `APPROVAL_BODY`
    is a public string documented in this repo, so a human or another
    automation could post a review with the same text; dismissing those
    would withdraw an unrelated merge-readiness signal.

    Trusted-body mode is for the already-approved short-circuit: an unsigned
    or tampered trailer must not skip posting a new signed approval once
    `FAIRE_REVIEW_COMMENT_HMAC_SECRET` is set (CREV-223). Dismissal
    identifies the App's live APPROVE independently of HMAC so a withhold
    still withdraws GitHub merge-readiness — unsigned and tampered bodies
    included.
    """
    user = review.get("user")
    login = user.get("login") if isinstance(user, dict) else None
    if review.get("state") != "APPROVED" or not is_faire_review_login(login):
        return False
    if require_trusted_body:
        return is_approval_review_body(review.get("body"))
    return True


def _live_self_approvals(
    reviews: list[dict[str, Any]], *, require_trusted_body: bool = False
) -> list[dict[str, Any]]:
    """Every still-live faire-review APPROVE on the PR, any commit SHA.

    GitHub's review decision is per reviewer identity: an APPROVE on an older
    commit still counts toward merge-readiness until it is dismissed (a later
    COMMENT review does not replace it). Callers that are *not* about to
    approve must withdraw all of these, not only one at the current head.
    """
    return [
        review
        for review in reviews
        if _is_live_self_approval(review, require_trusted_body=require_trusted_body)
    ]


def _find_live_self_approval_at_head(
    reviews: list[dict[str, Any]],
    head_sha: str,
    *,
    require_trusted_body: bool = True,
) -> dict[str, Any] | None:
    """faire-review's most recent still-live APPROVE review at the exact
    current `head_sha`, or None.

    Used only for the idempotent `already_approved` short-circuit: a live
    approval *at this SHA* is the decision this run would reach, so
    re-posting would add a timeline entry without changing merge-readiness.
    Dismissals use `_live_self_approvals` instead, because an approval on an
    older commit is still a live merge-readiness signal.

    When ``require_trusted_body`` is true (the default), `is_approval_review_body`
    additionally requires a valid trailer once the HMAC secret is configured
    (CREV-223).
    """
    candidates = [
        review
        for review in _live_self_approvals(
            reviews, require_trusted_body=require_trusted_body
        )
        if review.get("commit_id") == head_sha
    ]
    if not candidates:
        return None
    return max(
        candidates,
        key=lambda r: _parse_iso8601(r.get("submitted_at"))
        or datetime.datetime.min.replace(tzinfo=datetime.UTC),
    )


def _dismissal_message(head_sha: str, *, reason: str) -> str:
    short_sha = head_sha[:12]
    return f"Withdrawing previous approval for `{short_sha}` — {reason}."


def _dismiss_review(
    *, owner: str, repo: str, pr_number: int, review_id: int, message: str, token: str
) -> bool:
    """PUT the dismissal endpoint for `review_id`. Returns whether it landed.

    A 404 (review/PR no longer in a dismissable state) or 422 (e.g. already
    dismissed) is a benign race no-op, matching this module's convention for
    idempotent writes elsewhere (`approve_pr`, `_post_blocked_comment`). Any
    other non-2xx status raises — a failed dismissal must not silently claim
    the stale approval is gone.
    """
    endpoint = f"/repos/{owner}/{repo}/pulls/{pr_number}/reviews/{review_id}/dismissals"
    status, response_body = _gh_request(
        method="PUT", endpoint=endpoint, token=token, body={"message": message}
    )
    if 200 <= status < 300:
        return True
    if status in (404, 422):
        logger.warning(
            "review dismissal returned HTTP %d (treating as benign no-op); "
            "GitHub said: %s",
            status,
            response_body.decode("utf-8", errors="replace")[:500],
        )
        return False
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def dismiss_live_self_approval(
    *,
    owner: str,
    repo: str,
    pr_number: int,
    token: str,
    reviews: list[dict[str, Any]],
    message: str,
) -> bool:
    """Withdraw every still-live faire-review APPROVE on this PR.

    Call this whenever this run is *not* going to approve: surviving findings
    (a COMMENT review is about to land, which GitHub will not treat as
    replacing a prior APPROVE) or withholding for unresolved existing
    comments. An APPROVE on an older commit is still a live merge-readiness
    signal for this reviewer identity until dismissed — posting a comment
    alone never touches it.

    Identification does not require a trusted HMAC trailer: an unsigned
    pre-rollout or tampered live APPROVE is still GitHub-live and must be
    withdrawn when this run withholds (CREV-223).

    Returns True when at least one dismissal was submitted, False when there
    was nothing live to dismiss.
    """
    live = _live_self_approvals(reviews)
    if not live:
        return False
    dismissed_any = False
    for review in live:
        review_id = review.get("id")
        if not isinstance(review_id, int) or isinstance(review_id, bool):
            logger.warning(
                "live faire-review approval is missing an integer id; skipping"
            )
            continue
        if _dismiss_review(
            owner=owner,
            repo=repo,
            pr_number=pr_number,
            review_id=review_id,
            message=message,
            token=token,
        ):
            dismissed_any = True
    return dismissed_any


def post_blocked_comment(
    *,
    owner: str,
    repo: str,
    pr_number: int,
    head_sha: str,
    token: str,
    unresolved_comments: list[dict[str, Any]],
    summaries_block: str = "",
) -> BlockedCommentAction:
    """Post a new "withholding approval" comment on the PR.

    Never edits an earlier one: GitHub keeps an edited comment at its original
    timeline position, so an in-place refresh made re-runs look silent. A
    benign HTTP 422 is a soft no-op; any other non-2xx status raises.
    """
    body = _blocked_external_body(head_sha, unresolved_comments, summaries_block)
    endpoint = f"/repos/{owner}/{repo}/issues/{pr_number}/comments"
    status, response_body = _gh_request(
        method="POST", endpoint=endpoint, token=token, body={"body": body}
    )
    if 200 <= status < 300:
        return "posted"
    if status == 422:
        logger.warning(
            "blocked-comment POST returned HTTP 422 (treating as benign no-op); "
            "GitHub said: %s",
            response_body.decode("utf-8", errors="replace")[:500],
        )
        return "none"
    raise RuntimeError(
        f"GitHub returned HTTP {status} for {endpoint}: "
        f"{response_body.decode('utf-8', errors='replace')[:500]}"
    )


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--surviving-findings",
        required=True,
        type=Path,
        help="Path to conflict/surviving_findings.json.",
    )
    parser.add_argument(
        "--unresolved-comments",
        required=True,
        type=Path,
        help="Path to comments/unresolved_comments.json (unresolved existing "
        "comments; non-empty withholds approval).",
    )
    parser.add_argument(
        "--pr-comments",
        required=True,
        type=Path,
        help="Path to pr_comments.json (used to drop GitHub-resolved / "
        "PR-author-dismissed review threads and PR-author issue comments "
        "from the unresolved gate).",
    )
    parser.add_argument(
        "--pr-summary",
        required=True,
        type=Path,
        help="Path to pr_summary.json (used to resolve head_sha).",
    )
    parser.add_argument(
        "--failed-skills",
        type=_non_negative_int,
        default=0,
        help="Number of perform_reviews skills that failed or timed out. "
        "Non-zero withholds approval: the review is incomplete. This includes "
        "failed shadow skills, which can't be told apart from gate ones.",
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
        help="Only `production` and `swarm` approve on GitHub. `shadow` and `local` are no-ops.",
    )
    parser.add_argument(
        "--owner",
        default=None,
        help="Repository owner (org). Defaults to GITHUB_REPOSITORY_OWNER env "
        "var, then `Faire`.",
    )
    parser.add_argument(
        "--summaries",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to summaries/summaries.json (from "
            "collect_summaries.py). Its hidden-only summaries are folded into "
            "whichever review/comment this run posts (CREL-423)."
        ),
    )
    parser.add_argument(
        "--skills-path",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path to selected_skills_with_review_sets.json (or "
            "selected_skills_merged.json). Used to resolve each folded-in "
            "skill summary's metadata.product_area, and to find `shadow` "
            "skills, whose findings never withhold approval."
        ),
    )
    return parser.parse_args(argv)


def _positive_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed <= 0:
        raise argparse.ArgumentTypeError(f"expected positive integer, got {parsed}")
    return parsed


def _non_negative_int(value: str) -> int:
    try:
        parsed = int(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(f"expected integer, got {value!r}") from err
    if parsed < 0:
        raise argparse.ArgumentTypeError(f"expected non-negative integer, got {parsed}")
    return parsed


def _emit(summary: ApproveSummary) -> None:
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    run_mode: RunMode = args.run_mode
    if run_mode not in ("production", "swarm"):
        logger.info(
            "skipping GitHub approval; run-mode=%s (only `production` and `swarm` approve)",
            run_mode,
        )
        _emit(
            {
                "run_mode": run_mode,
                "approved": False,
                "skipped": True,
                "already_approved": False,
                "blocked_external_unresolved": False,
                "blocked_comment_action": "none",
                "dismissed_approval": False,
            }
        )
        return 0

    try:
        # `shadow` skills (VALI-832) never affect approval, whatever they find.
        shadow_skill_ids = load_shadow_skills(args.skills_path)
        findings, shadow_findings = split_shadow_findings(
            _read_findings(args.surviving_findings), shadow_skill_ids
        )
        if shadow_findings:
            logger.info(
                "ignoring %d finding(s) from shadow skill(s) for approval",
                len(shadow_findings),
            )
        # A failed skill still withholds approval even when it is a shadow one:
        # `perform_reviews.failed` is a bare count, and a skill can fail after
        # writing its findings file, so a shadow failure can't be told apart
        # from a gate failure. Approving over an unfinished gate review would
        # be worse than an occasional withheld approval.
        failed_skills = args.failed_skills
        token = os.environ.get("GH_TOKEN")
        if not token:
            logger.error(
                "Missing GH_TOKEN env var (faire-review App installation token)"
            )
            return 1
        owner = args.owner or os.environ.get("GITHUB_REPOSITORY_OWNER") or "Faire"
        head_sha = _resolve_head_sha(args.pr_summary)
        summaries_block = resolve_summaries_block(args.summaries, args.skills_path)

        if findings or failed_skills:
            # post_github_comments owns posting the inline COMMENT review, but
            # GitHub will not treat that COMMENT as replacing a prior APPROVE.
            # Withdraw any still-live faire-review approval (including one on
            # an older commit) so the PR is not mergeable under a stale green.
            # A skill that did not finish means the review is incomplete, so
            # it must not approve either, even with no findings.
            if findings:
                reason = f"{len(findings)} new finding(s) on this commit"
            else:
                reason = (
                    f"{failed_skills} review skill(s) did not finish on this commit"
                )
            logger.info(
                "%s; skipping approval (post_github_comments handles comments) "
                "and dismissing any live faire-review approval",
                reason,
            )
            reviews = _gh_get_paginated(
                endpoint=f"/repos/{owner}/{args.repo}/pulls/{args.pr_number}/reviews",
                token=token,
            )
            dismissed = dismiss_live_self_approval(
                owner=owner,
                repo=args.repo,
                pr_number=args.pr_number,
                token=token,
                reviews=reviews,
                message=_dismissal_message(head_sha, reason=reason),
            )
            _emit(
                {
                    "run_mode": run_mode,
                    "approved": False,
                    "skipped": True,
                    "already_approved": False,
                    "blocked_external_unresolved": False,
                    "blocked_comment_action": "none",
                    "dismissed_approval": dismissed,
                }
            )
            return 0

        pr_author = _resolve_pr_author(args.pr_summary)

        unresolved = _read_unresolved_comments(args.unresolved_comments)
        pr_comments = _read_pr_comments(args.pr_comments)
        before = len(unresolved)
        unresolved = drop_ineligible_unresolved(
            unresolved, pr_comments, pr_author=pr_author
        )
        dropped = before - len(unresolved)
        if dropped:
            logger.info(
                "dropped %d unresolved comment(s) already resolved, "
                "PR-author-dismissed (CREV-133), or authored by the PR "
                "author (CREV-377) per pr_comments.json",
                dropped,
            )
        before_hmac = len(unresolved)
        unresolved = merge_untrusted_faire_review_findings(unresolved, pr_comments)
        hmac_forced = len(unresolved) - before_hmac
        if hmac_forced:
            logger.info(
                "withholding on %d Faire Review finding(s) whose HMAC is "
                "missing or invalid (CREV-223); tampered or unsigned bodies "
                "must not help approval",
                hmac_forced,
            )
        if unresolved:
            logger.info(
                "%d unresolved existing comment(s); withholding approval "
                "(an already-flagged concern is still open)",
                len(unresolved),
            )
            reviews = _gh_get_paginated(
                endpoint=f"/repos/{owner}/{args.repo}/pulls/{args.pr_number}/reviews",
                token=token,
            )
            dismissed = dismiss_live_self_approval(
                owner=owner,
                repo=args.repo,
                pr_number=args.pr_number,
                token=token,
                reviews=reviews,
                message=_dismissal_message(
                    head_sha,
                    reason=(
                        f"{len(unresolved)} unresolved existing comment(s) "
                        "now block it"
                    ),
                ),
            )
            action = post_blocked_comment(
                owner=owner,
                repo=args.repo,
                pr_number=args.pr_number,
                head_sha=head_sha,
                token=token,
                unresolved_comments=unresolved,
                summaries_block=summaries_block,
            )
            _emit(
                {
                    "run_mode": run_mode,
                    "approved": False,
                    "skipped": True,
                    "already_approved": False,
                    "blocked_external_unresolved": True,
                    "blocked_comment_action": action,
                    "dismissed_approval": dismissed,
                }
            )
            return 0

        reviews = _gh_get_paginated(
            endpoint=f"/repos/{owner}/{args.repo}/pulls/{args.pr_number}/reviews",
            token=token,
        )
        if _find_live_self_approval_at_head(reviews, head_sha) is not None:
            # A same-head request runs this step again with nothing changed
            # (a duplicate webhook build, a re-request that turned up no new
            # thread activity). GitHub accepts a repeat APPROVE from the same
            # reviewer and records another review event, so re-posting would
            # add a timeline entry per build while leaving merge-readiness
            # exactly as it already is. The live approval at this exact SHA is
            # the decision this run would reach, so leave it standing.
            logger.info(
                "faire-review already has a live approval at %s; "
                "not submitting a duplicate",
                head_sha[:12],
            )
            _emit(
                {
                    "run_mode": run_mode,
                    "approved": False,
                    "skipped": True,
                    "already_approved": True,
                    "blocked_external_unresolved": False,
                    "blocked_comment_action": "none",
                    "dismissed_approval": False,
                }
            )
            return 0

        approved = approve_pr(
            owner=owner,
            repo=args.repo,
            pr_number=args.pr_number,
            head_sha=head_sha,
            token=token,
            summaries_block=summaries_block,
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
            "approved": approved,
            "skipped": False,
            "already_approved": False,
            "blocked_external_unresolved": False,
            "blocked_comment_action": "none",
            "dismissed_approval": False,
        }
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
