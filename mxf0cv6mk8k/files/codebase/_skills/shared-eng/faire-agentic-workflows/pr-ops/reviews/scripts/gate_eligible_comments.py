"""Gate-eligibility helpers for existing PR comments (CREV-133, CREV-377).

`fetch_pr_metadata` keeps *all* comments in `pr_comments.json` so dedup can
still match against resolved threads. Neither the approval gate nor dedup may
treat every one of those comments as an open, binding concern.

Two derived slices come out of this module, both precomputed at fetch time so
no LLM stage has to reproduce the rules:

``unresolved_gate`` — input to ``check_unresolved_comments``:

- A review comment on a thread with ``is_resolved: true`` is omitted.
- A review comment with ``author_thumbs_down: true`` is omitted. That flag is
  set only when the PR author (a human login) reacted with THUMBS_DOWN — never
  when the only reactors are bots (faire-review seeds 👎 on its own comments).
- Comments written by the PR author are **kept but annotated**
  ``blocking_eligible: false``. Authors narrate their own PRs — "still need to
  clean this up", "note the hack in X" — and cannot be blocked from merging by
  their own words: they own the merge decision. This replaces the LLM-judged
  CREV-267 "author future-work note" exception, which was unreliable.
  Annotating rather than deleting keeps the author's "fixed" / "intentional"
  answers visible, so they can still close a *reviewer's* concern — including
  a top-level reviewer issue comment, where GitHub gives no ``in_reply_to_id``
  linkage to group the answer with the question.
- Top-level issue comments written by a bot that is not a known AI reviewer
  (``REVIEWER_BOT_SLUGS``) are likewise kept but annotated
  ``blocking_eligible: false``. Those are process notices — Buildkite SOX
  "approval dismissed", PR Bot requirements, deploy and coverage status — not
  review feedback, and a fresh human approval or a green check resolves them.
  Decided from the author alone, never the body, so a reworded notice cannot
  start blocking approval again (Faire/backend#323281).
- Every other comment carries ``blocking_eligible: true``.

``dedup_pool`` — input to ``apply_dedup_filter``:

- Comments written by the PR author are omitted entirely. An existing comment
  may suppress a current-run finding only because that comment will itself hold
  the PR to the concern; an author comment no longer does (it is never
  blocking), so letting one suppress a finding would drop the concern on the
  floor and auto-approve a defect nobody is tracking.
- Faire Review comments whose HMAC is missing or invalid (once
  ``FAIRE_REVIEW_COMMENT_HMAC_SECRET`` is set) are omitted (CREV-223). An
  unsigned or tampered finding must not suppress a current-run duplicate and
  thereby help the PR get approved. When the secret is unset, this filter is
  a no-op so a missing Buildkite wire does not change dedup.
- Everything else is included, resolved and outdated comments alike: dedup
  deliberately compares against those.

Downstream: ``check_unresolved_comments`` evaluates only ``unresolved_gate``
and must never output a ``blocking_eligible: false`` entry; ``approve_pr``
independently drops any unresolved entry that is not gate-eligible or was
written by the PR author, so a stale LLM judgment cannot withhold approval.
"""

from __future__ import annotations

import logging
from typing import Any

from comment_signature import is_trusted_body
from stage_pr_comments import KNOWN_REVIEW_BOTS

logger = logging.getLogger(__name__)

FAIRE_REVIEW_BOT_SLUG = "faire-review"
FAIRE_REVIEW_BOT_LOGIN = "faire-review[bot]"
REVIEWER_BOT_SLUGS = frozenset(KNOWN_REVIEW_BOTS) | {
    "copilot",
    "copilot-pull-request-reviewer",
}
UNTRUSTED_FINDING_REASON = (
    "Faire Review comment signature missing or invalid; treating as still unresolved"
)


def _normalize_login(author: Any) -> str | None:
    if not isinstance(author, str) or not author:
        return None
    return author.lower()


def is_bot_login(author: Any) -> bool:
    """True when ``author`` looks like a GitHub App / bot login."""
    login = _normalize_login(author)
    if login is None:
        return False
    return login.endswith("[bot]") or login.endswith("-bot")


def is_faire_review_login(author: Any) -> bool:
    """True when ``author`` is the Faire Review GitHub App.

    GraphQL review-thread ``author.login`` is the bare app slug
    (``faire-review``); REST issue comments and review objects use
    ``faire-review[bot]``. Both must match or unsigned/tampered inline
    findings staged from GraphQL bypass HMAC gating (CREV-223).
    """
    login = _normalize_login(author)
    if login is None:
        return False
    return login in (FAIRE_REVIEW_BOT_LOGIN, FAIRE_REVIEW_BOT_SLUG)


def _is_untrusted_faire_review_comment(comment: dict[str, Any]) -> bool:
    """True when a Faire Review comment must not contribute toward approval.

    When the HMAC secret is unset, ``is_trusted_body`` is true (legacy). Once
    it is set, missing/invalid signatures are untrusted (CREV-223).
    """
    if not is_faire_review_login(comment.get("author")):
        return False
    body = comment.get("body")
    if not isinstance(body, str):
        body = ""
    return not is_trusted_body(body)


def is_gate_eligible_review_comment(comment: dict[str, Any]) -> bool:
    """True when a staged review comment may enter the unresolved approval gate.

    Resolution-based only (CREV-133). Authorship is handled by
    ``is_blocking_eligible``: a PR-author comment stays in the gate slice as
    context, flagged non-blocking, rather than being dropped.
    """
    if bool(comment.get("is_resolved")):
        return False
    if bool(comment.get("author_thumbs_down")):
        return False
    return True


def is_pr_author_comment(comment: dict[str, Any], *, pr_author: str | None) -> bool:
    """True when ``comment`` was written by the PR author (CREV-377).

    A bot ``pr_author`` still counts — the point is authorship of the PR, not
    humanness. Comparison is case-insensitive; GitHub logins are.
    """
    author = _normalize_login(pr_author)
    if author is None:
        return False
    return _normalize_login(comment.get("author")) == author


def is_process_bot_issue_comment(comment: dict[str, Any]) -> bool:
    """True for a top-level comment from a bot that is not a known AI reviewer.

    Uses the fetcher's ``author_is_bot`` flag when present and the login shape
    otherwise. Only reviewer bots (Codex, Cursor, Copilot, Claude, faire-review)
    raise reviewable concerns in issue comments; any other App is automation.
    """
    author = comment.get("author")
    login = _normalize_login(author)
    if login is None:
        return False
    flag = comment.get("author_is_bot")
    is_bot = flag if isinstance(flag, bool) else is_bot_login(author)
    if not is_bot:
        return False
    slug = login.removesuffix("[bot]")
    return slug not in REVIEWER_BOT_SLUGS


def is_blocking_eligible(
    comment: dict[str, Any], *, pr_author: str | None, issue_comment: bool = False
) -> bool:
    """True when a comment may, on its own, withhold approval (CREV-377).

    False for everything the PR author wrote about their own PR — root notes
    and thread replies alike. Replies are kept in the gate slice for their
    resolution value, but an author's own words never block their own merge.
    Also false for a top-level issue comment from a non-reviewer bot: process
    notices are not review feedback.
    """
    if is_pr_author_comment(comment, pr_author=pr_author):
        return False
    return not (issue_comment and is_process_bot_issue_comment(comment))


def pr_author_has_thumbs_down(
    reaction_groups: list[dict[str, Any]] | None,
    *,
    pr_author: str | None,
) -> bool:
    """True when the PR author (human) reacted THUMBS_DOWN.

    Bot reactors — including faire-review's seeded 👎 — are ignored. Only the
    PR author's own reaction counts as an independent dismissal signal.
    """
    author = _normalize_login(pr_author)
    if author is None or is_bot_login(pr_author):
        return False
    for group in reaction_groups or []:
        if group.get("content") != "THUMBS_DOWN":
            continue
        reactors = (group.get("reactors") or {}).get("nodes") or []
        for reactor in reactors:
            login = (reactor or {}).get("login")
            if is_bot_login(login):
                continue
            if _normalize_login(login) == author:
                return True
    return False


def _annotate(
    comment: dict[str, Any], *, pr_author: str | None, issue_comment: bool = False
) -> dict[str, Any]:
    """Copy ``comment`` with the ``blocking_eligible`` annotation added.

    A copy, not a mutation: the same dict objects live in the top-level
    ``review_comments`` / ``issue_comments`` arrays that dedup and other
    consumers read, and those must stay exactly as GitHub reported them.
    """
    return {
        **comment,
        "blocking_eligible": is_blocking_eligible(
            comment, pr_author=pr_author, issue_comment=issue_comment
        ),
    }


def _comment_arrays(pr_comments: dict[str, Any]) -> tuple[list[Any], list[Any]]:
    review_comments = pr_comments.get("review_comments") or []
    issue_comments = pr_comments.get("issue_comments") or []
    if not isinstance(review_comments, list):
        review_comments = []
    if not isinstance(issue_comments, list):
        issue_comments = []
    return review_comments, issue_comments


def unresolved_gate_payload(
    pr_comments: dict[str, Any], *, pr_author: str | None = None
) -> dict[str, Any]:
    """Slice of ``pr_comments`` that ``check_unresolved_comments`` evaluates.

    Omits resolved / author-dismissed review comments (CREV-133) and annotates
    every survivor with ``blocking_eligible`` (CREV-377). PR-author comments
    are annotated ``false`` rather than removed: the step still needs to read
    an author's "fixed" or "intentional" answer to decide whether a reviewer's
    concern is closed, but must never report one as unresolved itself.
    """
    review_comments, issue_comments = _comment_arrays(pr_comments)
    annotated_issue_comments = [
        _annotate(c, pr_author=pr_author, issue_comment=True)
        for c in issue_comments
        if isinstance(c, dict)
    ]
    non_blocking_bots = sorted(
        {
            str(c.get("author"))
            for c in annotated_issue_comments
            if is_process_bot_issue_comment(c)
        }
    )
    if non_blocking_bots:
        logger.warning(
            "Issue comments from non-reviewer bots are non-blocking; if one of "
            "these is a new AI reviewer, add it to REVIEWER_BOT_SLUGS: %s",
            ", ".join(non_blocking_bots),
            extra={"non_blocking_bots": non_blocking_bots},
        )
    return {
        "review_comments": [
            _annotate(c, pr_author=pr_author)
            for c in review_comments
            if isinstance(c, dict) and is_gate_eligible_review_comment(c)
        ],
        "issue_comments": annotated_issue_comments,
    }


def blocking_eligible_count(unresolved_gate: dict[str, Any]) -> int:
    """Number of ``unresolved_gate`` comments not flagged ``blocking_eligible: false``.

    A comment missing the flag, or carrying any value other than ``False``,
    counts.
    """
    review_comments, issue_comments = _comment_arrays(unresolved_gate)
    return sum(
        1
        for comment in [*review_comments, *issue_comments]
        if not isinstance(comment, dict)
        or comment.get("blocking_eligible") is not False
    )


def dedup_pool_payload(
    pr_comments: dict[str, Any], *, pr_author: str | None = None
) -> dict[str, Any]:
    """Slice of ``pr_comments`` that ``apply_dedup_filter`` compares against.

    Drops every PR-author comment (CREV-377). Suppressing a current-run finding
    against an existing comment is only safe when that comment will itself hold
    the PR to the concern — which is exactly what an author comment no longer
    does now that it can never block approval. Without this, an author noting a
    real defect ("this will NPE when the list is empty") would suppress the
    finding that re-discovers it, and nothing would be left to withhold
    approval.

    Resolved and outdated comments stay in the pool: dedup weighs them
    deliberately (a resolved thread means a human already closed the concern).
    """
    review_comments, issue_comments = _comment_arrays(pr_comments)
    return {
        "review_comments": [
            c
            for c in review_comments
            if isinstance(c, dict)
            and not is_pr_author_comment(c, pr_author=pr_author)
            and not _is_untrusted_faire_review_comment(c)
        ],
        "issue_comments": [
            c
            for c in issue_comments
            if isinstance(c, dict)
            and not is_pr_author_comment(c, pr_author=pr_author)
            and not _is_untrusted_faire_review_comment(c)
        ],
    }


def with_derived_slices(
    pr_comments: dict[str, Any],
    *,
    pr_author: str | None = None,
    stack_dedup_pool: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Return ``pr_comments`` with the derived slices attached.

    Single source of truth for the `pr_comments.json` shape. Every stage that
    reads a derived slice reads it from a file one of the fetchers wrote, and
    `fetch_sha_metadata` writes an always-empty version of the same file — so
    the two must agree on the key set or a SHA-mode run hands `apply_dedup_filter`
    a file with no `dedup_pool` in it at all.

    ``stack_dedup_pool`` is the Faire Review findings already posted on this
    PR's stack ancestors (see `stack_comments`), compared by
    `apply_dedup_filter` alongside ``dedup_pool``. It is fetched, not derived,
    so callers pass it in; it defaults to empty so the key is always present.
    It never feeds ``unresolved_gate``: a comment on another PR cannot be
    resolved on this one.
    """
    return {
        **pr_comments,
        "unresolved_gate": unresolved_gate_payload(pr_comments, pr_author=pr_author),
        "dedup_pool": dedup_pool_payload(pr_comments, pr_author=pr_author),
        "stack_dedup_pool": stack_dedup_pool
        or {"source_prs": [], "review_comments": []},
    }


def _normalize_comment_id(value: Any) -> int | None:
    """Normalize GraphQL/REST/LLM comment ids to int for stable dict lookup.

    ``databaseId`` is an int in GraphQL, but LLM-written
    ``unresolved_comments.json`` entries sometimes stringify ids. Treating
    ``74802`` and ``"74802"`` as distinct would fail open and let a resolved
    thread keep blocking approval (CREV-133).
    """
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, float) and value.is_integer():
        return int(value)
    if isinstance(value, str):
        stripped = value.strip()
        if not stripped:
            return None
        try:
            as_float = float(stripped)
        except ValueError:
            return None
        if as_float.is_integer():
            return int(as_float)
    return None


def drop_ineligible_unresolved(
    unresolved: list[dict[str, Any]],
    pr_comments: dict[str, Any],
    *,
    pr_author: str | None = None,
) -> list[dict[str, Any]]:
    """Remove unresolved-gate entries that cannot legitimately block approval.

    Defense in depth for ``approve_pr``: the LLM stage may still list a
    resolved Codex thread (CREV-133) or a PR-author comment it was told to
    treat as context only (CREV-377). Neither may withhold approval, so both
    are dropped here from the canonical artifact.

    Comment ids are normalized so int/string mismatches cannot fail open.

    Authorship is read from the **staged** comment only, never from the entry's
    own ``author`` field: that field is LLM-written, and trusting it would let a
    hallucinated ``author``/``comment_id`` pair silently discard a real reviewer
    concern and clear the way to approval. An entry whose id matches nothing
    staged therefore keeps blocking — the safe direction, and the same bias the
    gate prompt states (a wrongly-withheld approval costs a human click; a wrong
    auto-approval is the bug this gate exists to prevent).
    """
    by_id: dict[str, dict[int, dict[str, Any]]] = {"review": {}, "issue": {}}
    for kind, key in (("review", "review_comments"), ("issue", "issue_comments")):
        for comment in pr_comments.get(key) or []:
            if not isinstance(comment, dict):
                continue
            cid = _normalize_comment_id(comment.get("id"))
            if cid is not None:
                by_id[kind][cid] = comment

    kept: list[dict[str, Any]] = []
    for entry in unresolved:
        if not isinstance(entry, dict):
            continue
        kind = "issue" if entry.get("comment_type") == "issue" else "review"
        cid = _normalize_comment_id(entry.get("comment_id"))
        staged = by_id[kind].get(cid) if cid is not None else None
        if staged is None:
            # Unmatchable id: the LLM invented or mangled it. Keep it blocking.
            kept.append(entry)
            continue
        if not is_blocking_eligible(
            staged, pr_author=pr_author, issue_comment=kind == "issue"
        ):
            continue
        if kind == "review" and not is_gate_eligible_review_comment(staged):
            continue
        kept.append(entry)
    return kept


def merge_untrusted_faire_review_findings(
    unresolved: list[dict[str, Any]],
    pr_comments: dict[str, Any],
) -> list[dict[str, Any]]:
    """Force-withhold on unsigned/tampered Faire Review inline findings (CREV-223).

    Dedup already drops untrusted Faire Review comments so they cannot suppress
    a current-run finding. The remaining hole is an edited finding body that
    ``check_unresolved_comments`` reads as resolved. Inline review comments
    authored by faire-review that fail HMAC (secret configured) and are still
    gate-eligible are appended here so they cannot help the PR get approved.

    Issue comments are skipped: withhold/reemit markers are traces, not
    findings, and must not self-perpetuate the unresolved gate.
    """
    seen: set[int] = set()
    merged = list(unresolved)
    for entry in unresolved:
        if not isinstance(entry, dict) or entry.get("comment_type") == "issue":
            continue
        cid = _normalize_comment_id(entry.get("comment_id"))
        if cid is not None:
            seen.add(cid)

    for comment in pr_comments.get("review_comments") or []:
        if not isinstance(comment, dict):
            continue
        if not _is_untrusted_faire_review_comment(comment):
            continue
        if not is_gate_eligible_review_comment(comment):
            continue
        cid = _normalize_comment_id(comment.get("id"))
        if cid is None or cid in seen:
            continue
        seen.add(cid)
        merged.append(
            {
                "comment_id": cid,
                "comment_type": "review",
                "url": comment.get("url"),
                "path": comment.get("path"),
                "line": comment.get("line"),
                "author": comment.get("author"),
                "reason": UNTRUSTED_FINDING_REASON,
            }
        )
    return merged
