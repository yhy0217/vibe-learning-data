#!/usr/bin/env python3
"""
fetch_pr_metadata.py — Fetch PR artifacts (diff, changed files, summary, comments).

Runs `git diff <base>...<head>`, `gh pr view --json <fields>`, a paginated GraphQL query
for inline review threads, and a paginated REST call for issue-level
comments, then writes four required artifacts (and optionally
`changed_lines.json`) to caller-specified paths:

  --diff-out           the reviewed diff. By default this is the whole PR,
                       `git diff <base>...<head>` (the merge-base diff GitHub
                       shows, without the 300-file cap of `gh pr diff`), or
                       `gh pr diff` with `--diff-source gh` for callers with
                       no checkout of the repo.
                       When faire-review has already reviewed this PR, the
                       diff is instead scoped to the changes since its last
                       review: directly when the last-reviewed commit is still an
                       ancestor of head, or — after a rebase/force-push — via
                       `git patch-id` over the commits the PR owns (those in
                       `merge-base(base, head)..head`), which tells a Graphite
                       restack or a downstack merge that changed nothing (an
                       empty diff) from genuinely new work, which is scoped to
                       what differs from the last-reviewed tree (so an amended
                       commit contributes only its amendment). When the base
                       moved, that tree is replayed onto the current base
                       first, so upstream changes stay out of the anchor.
                       See `_resolve_review_base_from_traces`. On
                       incremental runs the retained hunks may include unchanged-
                       since-last-review `+` lines as reviewer context; finding
                       validation uses `--changed-lines-out`, not this file alone.
  --changed-files-out  lexically sorted, newline-delimited, one repo-relative
                       path per line, with a trailing newline — scoped to the
                       same window as the diff
  --changed-lines-out  optional. When set, writes changed_lines.json —
                       machine-readable post-image `+` line numbers that
                       findings may anchor on. Full-review runs write every
                       `+` line from the PR diff; incremental runs write the
                       intersection of `git diff review_base..head` additions
                       with the PR diff (true incremental lines only), plus PR
                       `+` lines that were not PR changes at the last review
                       (see `_pr_lines_new_since_review`). Its `deleted`
                       map holds the pre-image `-` lines a `side: "LEFT"`
                       finding may anchor on: every PR-diff deletion on a
                       full review, and on an incremental run the PR-diff
                       deletions the PR had not made yet at the last review
                       (`_deleted_since_review`; every PR deletion when the
                       base moved since then).
                       The orchestrator always passes this path; omitting it is
                       for external/manual callers that do not need the
                       artifact.
  --summary-out        pr_summary.json — enriched metadata (title, author login,
                       base/head ref+sha, counts, fetched_at timestamp). Also
                       carries `review_base_sha`: the base the diff was computed
                       against (the last-reviewed SHA when incremental, else the
                       PR base), and `review_base_on_old_base`: true when that
                       base is a reviewed commit on an older PR base than head
                       (the replay onto the current base failed), so files at
                       it also differ by upstream changes. `base_sha` stays the
                       true PR base so generated-file detection still reads
                       `.gitattributes` from it.
                       Also carries `already_reviewed`: true when faire-review
                       has already left a review trace at the exact current
                       head SHA (same-commit re-run). Exact head match only —
                       a pure restack that yields an empty window via patch-id
                       equivalence is NOT `already_reviewed`. Also carries
                       `needs_reemission`: true when a same-head match exists
                       but a newer Faire Review state exists for a different
                       SHA (branch returned after moving away). When both are
                       set, `same_head_reemit` holds `{kind, head_sha,
                       parent_url}` for the deterministic re-emission op.
                       Also carries `rebase_of_reviewed`: true when an
                       automatic run's head has no trace of its own but its
                       tree is exactly the newest trusted reviewed commit's
                       changes on head's base (`resolve_rebase_of_reviewed`),
                       and `rebase_of_reviewed_sha`, that reviewed commit (or
                       empty). Never true together with `already_reviewed`.
  --comments-out       pr_comments.json — `{ "review_comments": [...],
                       "issue_comments": [...], "unresolved_gate": {...},
                       "dedup_pool": {...} }`.
                       All review comments are included (outdated, resolved,
                       and file-level too) so dedup can still match against
                       them; each carries `outdated`, `is_resolved`,
                       `in_reply_to_id`, `author_thumbs_down`, and
                       `subject_type: "line"|"file"`. Thread resolution and
                       reply linkage come from GraphQL (`PullRequestReviewThread
                       .isResolved`, `PullRequestReviewComment.replyTo`).
                       `author_thumbs_down` is true only when the PR author
                       (human) reacted THUMBS_DOWN — bot-seeded 👎 (including
                       faire-review's own reaction seeds) never set it
                       (CREV-133). The nested `unresolved_gate` slice drops
                       resolved / author-dismissed review comments so
                       `check_unresolved_comments` cannot treat them as open,
                       and flags each survivor `blocking_eligible` — false for
                       the PR author's own comments (CREV-377), which stay
                       visible as resolution context but can never withhold
                       approval. The `dedup_pool` slice drops PR-author
                       comments outright so one cannot suppress a current-run
                       finding that nothing would then be left to block on.
                       Top-level issue comments exclude faire-review summary
                       comments, Linear bot comments (CREV-103), and the
                       shared-eng validation workflows' advisory skill/agent
                       review comments (CREV-377), PR Bot FSR notices, and
                       Samurai's agent-session status comment so none can be
                       mistaken for review feedback.
                       With `--stack-dedup on`, the `stack_dedup_pool` slice
                       holds the trusted Faire Review findings already posted
                       on this PR's stack ancestors (`{ "source_prs": [...],
                       "review_comments": [...] }`, see `stack_comments`), so
                       dedup does not repost a parent's finding on a child.
                       Empty when off, when `already_reviewed` (dedup does not
                       run then), or when the PR is not stacked.
  --prior-summaries-out
                       optional. When set, writes prior_summaries.json —
                       `{ "summaries": [{"skill_id", "summary", "comment_id",
                       "url"}] }`, the text currently in each skill's
                       faire-review summary comment (trusted bodies only; see
                       `summaries_artifact.prior_summaries`). The
                       `perform_reviews` prompt hands each `include_summary`
                       skill its entry so it returns a merged summary instead
                       of restating it, and `post_summary_comments` edits that
                       comment in place.
  --review-base-files-out
                       optional directory. Always cleared. In an incremental
                       round whose review base is not on an older PR base, it
                       then holds each file changed in this round as it was at
                       the review base, at `<dir>/<path>`, so review agents can
                       read the version the last review saw without a shell.
                       Left empty when `already_reviewed`: no step that reads
                       it runs then.
  --pr-full-diff-out   optional. When set, writes the unfiltered whole-PR diff
                       (the same diff `--diff-out` narrows on an incremental
                       round), so agents can check how code behaved before the
                       PR without running `git diff`.
  --pr-base-files-out  optional directory. Always cleared. Then holds each file
                       the whole PR changed as it was at the merge base of the
                       PR base and head (the code before the PR), at
                       `<dir>/<path>`, on full and incremental rounds alike.
                       Left empty when `already_reviewed`: no step that reads
                       it runs then.

                       Both snapshot directories skip files that did not exist
                       at the snapshot, are not regular text files within the
                       size limit, or have unsafe paths, and hold a generated
                       `.gitignore` (see `snapshot_files`). A failure to write
                       `pr_full.diff` or a snapshot directory is logged and
                       never fails this script; the snapshot then counts 0.

A JSON summary is printed to stdout for orchestrator `outputs:` wiring:
    {"already_reviewed": true|false, "needs_reemission": true|false,
     "rebase_of_reviewed": true|false, "rebase_of_reviewed_sha": "<sha>"|"",
     "incremental_review": true|false, "review_base_sha": "<sha>",
     "review_base_on_old_base": true|false, "review_scope_full_pr": true|false,
     "review_base_files_staged": <int>, "review_base_files_skipped": <int>,
     "pr_base_files_staged": <int>, "pr_base_files_skipped": <int>,
     "head_sha": "<sha>",
     "review_threads_cache_outcome": "reuse"|"refetch"|"disabled",
     "review_threads_cache_reason": "<code>"|"",
     "review_threads_cache_age_seconds": <int>,
     "blocking_eligible_count": <int>,
     "stack_source_prs": <int>, "stack_dedup_comments": <int>}

`incremental_review` is true when the diff was scoped to the changes since
faire-review's last review; `review_base_sha` and `head_sha` bound that window
(on a full review `review_base_sha` is the PR base). The reviewer prompts read
all three so review agents know the artifacts are scoped to this round and do
not spend turns reconciling them with the whole-PR counts in `pr_summary.json`.
`review_base_on_old_base` is true when `review_base_sha` is a reviewed commit on
an older PR base than head (the replay onto the current base failed); the
prompts then do not send agents to files at it. `review_scope_full_pr` is true
when an incremental round kept every PR line in scope because the PR as
reviewed could not be compared. Both also land in the Buildkite job log, which
does not echo this script's stderr warnings.

The `review_threads_cache_*` fields report whether the review-thread pager was
skipped in favour of the cached baseline, and why not when it wasn't. They exist
because `review_threads_cache`'s log lines go to stderr, which the agent runner
does not echo — without them the reuse rate and the dominant refetch reason are
unobservable from a Buildkite job log, so the cache TTL cannot be tuned on
evidence. `reason` is one of `review_threads_cache.REASON_*`, empty on reuse.
`age_seconds` is the baseline's age, or -1 when there was none. `outcome` is
always `disabled` when `already_reviewed and not needs_reemission` — the
cache is bypassed there regardless of `--cache-dir`, since a
resolved-without-comment thread has no signal the cache's REST probe can see,
and this run's `unresolved_gate` output is what `check_unresolved_comments`
acts on right now (see `fetch()`).

`blocking_eligible_count` is the number of `unresolved_gate` comments not
flagged `blocking_eligible: false` (see
`gate_eligible_comments.blocking_eligible_count`). The orchestrator runs
`check_unresolved_comments` when it is not 0 and
`skip_check_unresolved_comments` when it is 0.

The orchestrator gates expensive review/model stages on `already_reviewed`.
When `already_reviewed` and not `needs_reemission`, the run stops after
metadata (no paid model ops). When `needs_reemission`, a single deterministic
`reemit_same_head_review` script re-posts the historical state without models.
When `rebase_of_reviewed`, the run stops after metadata too, and also skips the
comment gate and approval, so the newest Faire Review state stays as it is.

Parent directories are created automatically.

Usage:
    python3 fetch_pr_metadata.py --repo <repo> --pr-number <n> \
                                 --diff-out <path> \
                                 --changed-files-out <path> \
                                 [--changed-lines-out <path>] \
                                 --summary-out <path> \
                                 --comments-out <path> \
                                 [--prior-summaries-out <path>] \
                                 [--review-base-files-out <dir>] \
                                 [--pr-full-diff-out <path>] \
                                 [--pr-base-files-out <dir>]

Exit codes:
    0 — Success.
    1 — `gh` subprocess failed, malformed JSON from gh, write failure, or
        invalid arguments.
"""

from __future__ import annotations

import argparse
import datetime
import json
import logging
import os
import re
import subprocess  # nosec B404
import sys
from pathlib import Path
from typing import Any, Literal, TypedDict

import review_threads_cache
import stack_comments
from advisory_review_comments import is_advisory_review_bot_comment
from approve_pr import (
    BLOCKED_EXTERNAL_MARKER,
    is_approval_review_body,
    parse_reviewed_sha_marker,
)
from comment_signature import is_trusted_body
from diff_changed_lines import (
    intersect_changed_lines,
    normalize_old_diff_path,
    parse_changed_new_lines,
    parse_deleted_old_lines,
    serialize_changed_lines,
)
from gate_eligible_comments import (
    blocking_eligible_count,
    is_faire_review_login,
    pr_author_has_thumbs_down,
    with_derived_slices,
)
from impact_bot_comments import is_impact_only_bot_issue_comment
from post_github_comments import is_findings_review_body
from pr_bot_comments import is_pr_bot_comment_author
from repo_paths import normalize_diff_path
from samurai_status_comments import is_samurai_status_comment
from snapshot_files import StageResult, stage_snapshot_or_skip, write_text_or_skip
from summaries_artifact import is_summary_comment, prior_summaries
from ticket_linkage_comments import is_linear_bot

# Matches a unified-diff hunk header, capturing the pre-image and post-image
# start lines so a hunk's deleted and added lines can be intersected with the
# lines another diff changed.
_HUNK_HEADER_RE = re.compile(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@")
# Same header, capturing both ranges: old length, new start, new length.
_HUNK_RANGES_RE = re.compile(r"^@@ -\d+(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")

logger = logging.getLogger(__name__)

# A trace is only honored when its body matches one of faire-review's own
# signatures, it was authored by the faire-review App, AND (when
# FAIRE_REVIEW_COMMENT_HMAC_SECRET is set) the HMAC trailer verifies
# (CREV-223). The body signatures alone are public (documented in this repo),
# so without the author gate anyone could post an issue comment carrying the
# withhold marker + a reviewed-sha for the current head, advance the anchor
# to head, and drive an empty review → auto-approval. The HMAC check is what
# makes a later edit of a bot comment untrustworthy: a tampered or stripped
# trailer cannot contribute toward approval.

# Hidden markers for deterministic same-head re-emission comments so a replay
# is itself a trusted Faire Review state (next run sees it as newest → no-op).
REEMIT_MARKER = "[//]: # (faire-review-reemit)"
REEMIT_KIND_PREFIX = "[//]: # (faire-review-reemit-kind: "
TraceKind = str  # "approval" | "findings" | "withhold"

# PR Bot sets this to the requester's login when a person types `/review`. A
# person's explicit request always gets a review, never the pure-rebase skip.
REQUESTED_BY_ENV = "FAIRE_REVIEW_REQUESTED_BY"
# Run modes that PR Bot or Buildkite dispatch automatically. `local` is a person
# running Faire Review by hand, so it never takes the pure-rebase skip.
REBASE_SKIP_RUN_MODES = frozenset({"production", "swarm", "shadow"})
# A base-branch change this long before the reviewed commit was created still
# blocks the pure-rebase skip, to absorb clock skew on the committer's machine.
_BASE_CHANGE_CLOCK_SKEW = datetime.timedelta(hours=1)


def _is_faire_review_author(obj: dict[str, Any]) -> bool:
    """True when a review/comment object was authored by the faire-review App."""
    login = (obj.get("user") or {}).get("login")
    return is_faire_review_login(login)


def _pr_number_arg(value: str) -> int:
    """argparse type for `--pr-number` that tolerates a whole-number float
    string (`"30561.0"`) in addition to a plain int (`"30561"`).

    The agent runtime declares the profile's `pr_number` input as
    `type: number`, so the live merge-webhook path can render it into this
    arg as `"30561.0"`. A PR number is conceptually an integer; accept the
    whole-number float form and reject genuine non-integers.
    """
    try:
        as_float = float(value)
    except ValueError as err:
        raise argparse.ArgumentTypeError(
            f"PR number must be an integer, got {value!r}"
        ) from err
    if not as_float.is_integer():
        raise argparse.ArgumentTypeError(
            f"PR number must be a whole number, got {value!r}"
        )
    return int(as_float)


_VIEW_FIELDS = (
    "number,title,author,state,url,body,baseRefName,baseRefOid,headRefName,"
    "headRefOid,changedFiles,additions,deletions,commits,"
    "isDraft,labels,headRepository,headRepositoryOwner"
)

# Reactor is a union — select login via Actor (verified live against
# Faire/frontend#74802). Page sizes are cost-driven: GitHub charges GraphQL
# points for max-possible connections ((1 + threads + threads×comments) / 100),
# so the old 100×100 shape cost 101 points per call and drained the shared
# installation pool. 50×25 costs 13. reactors(first:) is cost-free — it only
# counts toward the 500k node cap. Truncation never loses data: every nested
# connection carries pageInfo, and the fetchers below page threads via
# $endCursor, overflow comments via `_fetch_remaining_thread_comments`, and
# overflow reactors via the REST reactions API.
_COMMENT_FIELDS = """
              databaseId
              url
              path
              line
              originalLine
              body
              outdated
              author { login __typename }
              replyTo { databaseId }
              reactionGroups {
                content
                reactors(first: 5) {
                  pageInfo { hasNextPage }
                  nodes { ... on Actor { login } }
                }
              }
"""

_REVIEW_THREADS_QUERY = """
query($owner: String!, $name: String!, $number: Int!, $endCursor: String) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      reviewThreads(first: 50, after: $endCursor) {
        pageInfo { hasNextPage endCursor }
        nodes {
          id
          isResolved
          subjectType
          diffSide
          comments(first: 25) {
            pageInfo { hasNextPage endCursor }
            nodes {<<COMMENT_FIELDS>>}
          }
        }
      }
    }
  }
}
""".replace(
    "<<COMMENT_FIELDS>>", _COMMENT_FIELDS
)

_THREAD_COMMENTS_QUERY = """
query($id: ID!, $endCursor: String) {
  node(id: $id) {
    ... on PullRequestReviewThread {
      comments(first: 25, after: $endCursor) {
        pageInfo { hasNextPage endCursor }
        nodes {<<COMMENT_FIELDS>>}
      }
    }
  }
}
""".replace(
    "<<COMMENT_FIELDS>>", _COMMENT_FIELDS
)

# Timeline items are chronological, so the newest few base-branch events are
# enough to tell whether any happened after a given time.
_BASE_CHANGE_EVENTS_QUERY = """
query($owner: String!, $name: String!, $number: Int!) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      timelineItems(
        last: 5
        itemTypes: [
          BASE_REF_CHANGED_EVENT
          BASE_REF_FORCE_PUSHED_EVENT
          AUTOMATIC_BASE_CHANGE_SUCCEEDED_EVENT
        ]
      ) {
        nodes {
          __typename
          ... on BaseRefChangedEvent { createdAt }
          ... on BaseRefForcePushedEvent { createdAt }
          ... on AutomaticBaseChangeSucceededEvent { createdAt }
        }
      }
    }
  }
}
"""

# REST reaction `content` values mapped to the GraphQL ReactionContent enum so
# a REST refetch can rebuild `reactionGroups` in the shape
# `pr_author_has_thumbs_down` consumes.
_REST_REACTION_TO_GRAPHQL = {
    "+1": "THUMBS_UP",
    "-1": "THUMBS_DOWN",
    "laugh": "LAUGH",
    "confused": "CONFUSED",
    "heart": "HEART",
    "hooray": "HOORAY",
    "rocket": "ROCKET",
    "eyes": "EYES",
}


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(argv: list[str]) -> subprocess.CompletedProcess[str]:
    # A diff can carry bytes that are not UTF-8 (for example a Windows-1252
    # source file); replace them rather than fail the review.
    return subprocess.run(  # nosec B603
        argv,
        check=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        capture_output=True,
    )


def _run_unchecked(argv: list[str]) -> subprocess.CompletedProcess[str]:
    """Run a subprocess without raising on non-zero exit (used for the ancestor
    check, which uses exit codes as boolean signals)."""
    return subprocess.run(  # nosec B603
        argv, check=False, text=True, capture_output=True
    )


def _git_is_ancestor(maybe_ancestor: str, head_sha: str) -> bool:
    """True iff `maybe_ancestor` is an ancestor of (or equal to) `head_sha`.

    Unlike `checkout_sha._git_is_ancestor`, any non-zero exit maps to False so
    the caller can pick a different strategy (rebase-aware resolution, or the
    full-PR fallback) rather than failing the run.
    """
    return (
        _run_unchecked(
            ["git", "merge-base", "--is-ancestor", maybe_ancestor, head_sha]
        ).returncode
        == 0
    )


def _git_diff(base_sha: str, head_sha: str) -> str:
    return _run(["git", "diff", f"{base_sha}..{head_sha}"]).stdout


def _filter_diff_to_lines(
    source_diff: str,
    keep_by_file: dict[str, set[int]],
    keep_deleted_by_file: dict[str, set[int]] | None = None,
) -> tuple[str, list[str]]:
    """Narrow `source_diff` to the hunks whose added lines intersect `keep_by_file`.

    A hunk is also kept when its deleted lines (pre-image coordinates) intersect
    `keep_deleted_by_file`, so a round that only deletes code still shows the
    reviewer what it deleted.

    `source_diff` is the authoritative PR diff and `keep_by_file` is the set of
    post-image (head) line numbers changed since the last review — both in head
    coordinates, so the intersection is well defined. The result is the PR diff
    restricted to hunks that changed since the last review. Because the source
    is the PR diff, the output can never contain upstream/base-branch lines
    (merged into the branch after the last review) or reverted lines (net-zero
    in the PR diff) — those simply aren't in the source.

    Retained hunks may still include unchanged-since-last-review `+` lines as
    reviewer context. Deterministic finding validation must NOT parse this
    filtered diff for the changed-line set; use the true incremental lines
    (intersection of `git diff review_base..head` with the PR diff) written to
    `changed_lines.json` instead.

    Returns (filtered_diff, files_with_kept_hunks). The body line-number
    accounting mirrors `diff_changed_lines.parse_changed_new_lines` so the head
    coordinates line up exactly.
    """
    lines = source_diff.splitlines()
    out: list[str] = []
    files_kept: list[str] = []
    i, n = 0, len(lines)
    while i < n:
        if not lines[i].startswith("diff --git "):
            i += 1
            continue
        end = i + 1
        while end < n and not lines[end].startswith("diff --git "):
            end += 1
        section = lines[i:end]
        i = end

        first_hunk = next(
            (k for k, ln in enumerate(section) if ln.startswith("@@")), len(section)
        )
        header = section[:first_hunk]
        path: str | None = None
        old_path: str | None = None
        for ln in header:
            if ln.startswith("--- "):
                raw = ln[4:]
                old_path = None if raw == "/dev/null" else normalize_old_diff_path(raw)
            if ln.startswith("+++ "):
                raw = ln[4:]
                path = old_path if raw == "/dev/null" else normalize_diff_path(raw)
        keep = keep_by_file.get(path, set()) if path is not None else set()
        keep_deleted = (
            (keep_deleted_by_file or {}).get(path, set()) if path is not None else set()
        )

        kept: list[str] = []
        k = first_hunk
        while k < len(section):
            match = _HUNK_HEADER_RE.match(section[k])
            body_end = k + 1
            while body_end < len(section) and not section[body_end].startswith("@@"):
                body_end += 1
            hunk = section[k:body_end]
            old_line = int(match.group(1)) if match else 0
            new_line = int(match.group(2)) if match else 0
            plus_lines: set[int] = set()
            minus_lines: set[int] = set()
            for body in hunk[1:]:
                if body.startswith("+"):
                    plus_lines.add(new_line)
                    new_line += 1
                elif body.startswith("-"):
                    minus_lines.add(old_line)
                    old_line += 1
                elif body.startswith(" "):
                    new_line += 1
                    old_line += 1
            if plus_lines & keep or minus_lines & keep_deleted:
                kept.extend(hunk)
            k = body_end

        if kept and path is not None:
            out.extend(header)
            out.extend(kept)
            files_kept.append(path)

    text = "\n".join(out) + "\n" if out else ""
    return text, sorted(files_kept)


def _deleted_since_review(
    review_base_sha: str,
    head_sha: str,
    pr_base_sha: str | None,
    pr_deleted: dict[str, set[int]],
) -> dict[str, set[int]] | None:
    """PR-diff deleted lines that the PR did not delete yet at the last review.

    A LEFT-side finding cites the file as it is at the PR's merge base. The PR
    as reviewed is `_reviewed_fork_point(review_base, pr_base)..review_base`;
    when that fork point is the merge base head sits on now, both diffs number
    deleted lines against the same tree, so the lines deleted this round are
    the head PR deletions minus the reviewed PR deletions, compared by line
    number. Returns None (the caller keeps every PR deletion) when the base
    moved since the review, no fork point can be found, or git fails.
    """
    if not any(pr_deleted.values()):
        return {}
    if pr_base_sha is None or not _ensure_commit_present(pr_base_sha):
        return None
    try:
        reviewed_fork = _reviewed_fork_point(review_base_sha, pr_base_sha)
        if reviewed_fork is None or reviewed_fork != _git_merge_base(
            pr_base_sha, head_sha
        ):
            return None
        # Unquoted paths, like `_pr_diff`: git otherwise octal-escapes
        # non-ASCII bytes and the keys would not match `pr_deleted`.
        reviewed_deleted = parse_deleted_old_lines(
            _run(
                [
                    "git",
                    "-c",
                    "core.quotePath=false",
                    "diff",
                    f"{reviewed_fork}..{review_base_sha}",
                ]
            ).stdout
        )
    except subprocess.CalledProcessError as exc:
        logger.warning(
            "Could not compare deletions with reviewed commit %s: %s",
            review_base_sha,
            exc,
        )
        return None
    out: dict[str, set[int]] = {}
    for path, lines in pr_deleted.items():
        new = lines - reviewed_deleted.get(path, set())
        if new:
            out[path] = new
    return out


def _ensure_commit_present(sha: str) -> bool:
    """Make sure `sha` exists locally, fetching it from origin if needed.

    A force-pushed last-reviewed commit is orphaned on the remote but stays
    fetchable by SHA (`uploadpack.allowReachableSHA1InWant`), the same path
    `checkout_sha` relies on. Returns False if it can't be made available.
    """
    if _run_unchecked(["git", "cat-file", "-e", f"{sha}^{{commit}}"]).returncode == 0:
        return True
    return _run_unchecked(["git", "fetch", "--quiet", "origin", sha]).returncode == 0


def _git_merge_base(a: str, b: str) -> str | None:
    result = _run_unchecked(["git", "merge-base", a, b])
    return result.stdout.strip() if result.returncode == 0 else None


def _range_has_merges(base: str, head_sha: str) -> bool:
    out = _run(["git", "rev-list", "--min-parents=2", f"{base}..{head_sha}"]).stdout
    return bool(out.strip())


def _rev_list(base: str, ref: str, *, exclude: tuple[str, ...] = ()) -> list[str]:
    """Commits in `base..ref`, minus everything reachable from `exclude`.

    `exclude` drops commits the PR does not own — the base branch's own history,
    which `base..ref` alone still walks when `base` is the fork point of a
    branch copy that a Graphite restack has since rewritten.
    """
    argv = ["git", "rev-list", "--no-merges", f"{base}..{ref}"]
    argv.extend(f"^{sha}" for sha in exclude)
    return [line.strip() for line in _run(argv).stdout.splitlines() if line.strip()]


def _commit_patch_id(commit: str) -> str | None:
    """Base-independent fingerprint of a commit's diff, or None for a no-op.

    `git patch-id` normalizes away line offsets, so a commit and its rebased
    copy share an id even though their SHAs differ — this is what lets
    `_rebase_aware_base` tell genuinely new work from a restack. `--verbatim`
    keeps whitespace significant: on Python/YAML/Makefiles an indentation-only
    amendment is behavior-changing, so it must NOT collapse to the reviewed
    patch's id (which the default whitespace-coalescing mode would do).
    """
    diff = _run(
        ["git", "diff-tree", "-p", "--no-commit-id", "--no-color", commit]
    ).stdout
    if not diff.strip():
        return None
    result = subprocess.run(  # nosec B603 B607
        ["git", "patch-id", "--verbatim"],
        input=diff,
        check=True,
        text=True,
        capture_output=True,
    )
    fields = result.stdout.split()
    return fields[0] if fields else None


def _rebase_aware_base(
    candidate: str, head_sha: str, pr_base_sha: str | None
) -> str | None:
    """Anchor base for a `candidate` that is no longer an ancestor of head.

    After a rebase/force-push the recorded SHA is orphaned. Fingerprint the
    previously-reviewed commits by patch-id and check whether any commit on the
    current head carries a genuinely new patch. A pure restack (no new patches)
    yields head itself — an empty window. Any git error, a merge in the range,
    or no common ancestor returns None so the caller takes the full-PR fallback.

    When there is new work, anchor at `candidate` itself: `candidate..head` is
    exactly what differs from the tree the last review saw, so an amended
    commit contributes only its amendment, not the whole commit (on a
    one-commit branch, the whole PR). When the restack also moved the base,
    `resolve_incremental_base` replaces `candidate` with its replay onto the
    current base (`_replay_onto_current_base`), so the anchor carries no
    upstream changes.

    Both walks are scoped to the commits the PR owns, i.e. those in
    `merge-base(pr_base_sha, head)..head`. `merge-base(candidate, head)` is NOT
    that boundary: a Graphite restack replays the branch onto a moved parent, so
    the pre-restack copy forked off further back, and everything the restack
    pulled in — new trunk commits, or the merged downstack PR — sits between the
    two. No earlier review has seen those patches, so an unscoped walk counts
    them as new work and a pure restack stops being an empty window (CREV-403).
    They are not the PR's changes and never reach the reviewed diff
    (`_filter_diff_to_lines` keeps PR-diff hunks only), so this scoping loses
    no coverage.

    `pr_base_sha` is the PR's current base SHA. Without one, or when it cannot
    be fetched, there is no dependable boundary, so the caller takes the
    full-PR fallback.
    """
    if pr_base_sha is None:
        return None
    try:
        if not _ensure_commit_present(candidate) or not _ensure_commit_present(
            pr_base_sha
        ):
            return None
        pr_fork_point = _git_merge_base(pr_base_sha, head_sha)
        reviewed_bound = _git_merge_base(candidate, head_sha)
        if pr_fork_point is None or reviewed_bound is None:
            return None
        if _range_has_merges(pr_fork_point, head_sha):
            return None
        reviewed_patch_ids = {
            pid
            for commit in _rev_list(reviewed_bound, candidate, exclude=(pr_fork_point,))
            if (pid := _commit_patch_id(commit)) is not None
        }
        for commit in _rev_list(pr_fork_point, head_sha):
            pid = _commit_patch_id(commit)
            if pid is not None and pid not in reviewed_patch_ids:
                return candidate
        return head_sha
    except subprocess.CalledProcessError:
        return None


def _commit_signatures(base: str, ref: str) -> list[tuple[str, tuple[str, ...]]]:
    """`(sha, (author email, author time, subject))` for the non-merge commits
    in `base..ref`, newest first.
    """
    out = _run(
        [
            "git",
            "log",
            "--no-merges",
            "--format=%H%x00%ae%x00%at%x00%s",
            f"{base}..{ref}",
        ]
    ).stdout
    commits = []
    for line in out.splitlines():
        sha, *signature = line.split("\0")
        commits.append((sha, tuple(signature)))
    return commits


def _reviewed_fork_point(reviewed_sha: str, pr_base_sha: str) -> str | None:
    """Where the reviewed PR branched off its base at review time.

    That is `merge-base(reviewed_sha, pr_base_sha)` unless the base itself
    was rewritten since the review (the downstack branch was amended). Then
    the old downstack commits sit above that merge base on `reviewed_sha`'s
    side, and their rewritten copies on `pr_base_sha`'s side. An amend or a
    restack keeps a commit's author, author date and subject, so the newest
    commit on `reviewed_sha`'s side with such a twin on `pr_base_sha`'s side
    is the old base tip. A downstack amend that also rewords the commit has no
    twin, and the merge base is returned.
    """
    fork = _git_merge_base(reviewed_sha, pr_base_sha)
    if fork is None:
        return None
    rewritten = {signature for _, signature in _commit_signatures(fork, pr_base_sha)}
    if rewritten:
        for sha, signature in _commit_signatures(fork, reviewed_sha):
            if signature in rewritten:
                return sha
    return fork


def _replay_onto_current_base(
    reviewed_sha: str, head_sha: str, pr_base_sha: str
) -> str | None:
    """The reviewed PR changes replayed onto the base `head_sha` sits on now.

    When the base moved since the review (a restack onto a newer trunk, or
    trunk merged into the branch), `reviewed_sha` sits on the old base, so
    `reviewed_sha..head` also carries the upstream changes, and
    `git show <anchor>:<path>` shows the old upstream text. Neither should
    take the reviewer's attention. The replay is what head would be if the
    author had only restacked: the changes in
    `_reviewed_fork_point(reviewed_sha, pr_base_sha)..reviewed_sha`, merged
    onto `merge-base(pr_base_sha, head_sha)` with `git merge-tree`, as a local
    commit with that fork point as its parent. `replay..head` then holds only
    the author's changes since the review.

    Returns None, so the caller keeps `reviewed_sha`, when the base did not
    move (`reviewed_sha` is already exact), when the replay conflicts, or on
    any git error, including a git older than 2.40 without
    `merge-tree --write-tree --merge-base`. The caller's PR-diff filtering
    keeps upstream-only lines out of the review in that case too.
    """
    try:
        if not _ensure_commit_present(pr_base_sha):
            return None
        reviewed_fork = _reviewed_fork_point(reviewed_sha, pr_base_sha)
        current_fork = _git_merge_base(pr_base_sha, head_sha)
        if reviewed_fork is None or current_fork is None:
            return None
        if reviewed_fork == current_fork:
            return None
        merged = _run_unchecked(
            [
                "git",
                "merge-tree",
                "--write-tree",
                f"--merge-base={reviewed_fork}",
                current_fork,
                reviewed_sha,
            ]
        )
        tree = merged.stdout.split()
        if merged.returncode != 0 or not tree:
            logger.warning(
                "Could not replay reviewed commit %s onto %s (git merge-tree "
                "exit %d: a conflict, or git older than 2.40); the review base "
                "stays on the old PR base",
                reviewed_sha,
                current_fork,
                merged.returncode,
            )
            return None
        return _run(
            [
                "git",
                "-c",
                "user.name=Faire Review",
                "-c",
                "user.email=faire-review@invalid",
                "commit-tree",
                tree[0],
                "-p",
                current_fork,
                "-m",
                f"Faire Review: {reviewed_sha} replayed onto {current_fork}",
            ]
        ).stdout.strip()
    except subprocess.CalledProcessError as exc:
        logger.warning(
            "Could not replay reviewed commit %s onto the current PR base: %s",
            reviewed_sha,
            exc,
        )
        return None


def _anchor_on_old_base(anchor: str, head_sha: str, pr_base_sha: str | None) -> bool:
    """True when files at `anchor` also differ from head by upstream changes.

    That is the case when the base moved since the review and the replay onto
    the current base failed, so `resolve_incremental_base` kept the reviewed
    commit: its fork point is not the one head sits on. A replay, or a
    reviewed commit on an unchanged base, shares head's fork point, and an
    anchor at head itself has nothing to compare. When the fork points cannot
    be checked, returns True, so the review prompts do not send agents to
    `anchor`.
    """
    if anchor == head_sha:
        return False
    if pr_base_sha is None:
        return True
    try:
        if not _ensure_commit_present(pr_base_sha):
            return True
        anchor_fork = _reviewed_fork_point(anchor, pr_base_sha)
        current_fork = _git_merge_base(pr_base_sha, head_sha)
    except subprocess.CalledProcessError:
        return True
    return anchor_fork is None or anchor_fork != current_fork


def _hunk_ranges(diff_text: str) -> dict[str, list[tuple[int, int, int]]]:
    """Per post-image path, the `(new_start, new_len, old_len)` of each hunk."""
    ranges: dict[str, list[tuple[int, int, int]]] = {}
    path: str | None = None
    in_hunks = False
    for line in diff_text.splitlines():
        if line.startswith("diff --git "):
            path, in_hunks = None, False
        elif not in_hunks and line.startswith("+++ "):
            raw = line[4:]
            path = None if raw == "/dev/null" else normalize_diff_path(raw)
        elif match := _HUNK_RANGES_RE.match(line):
            in_hunks = True
            if path is not None:
                old_len, new_start, new_len = match.groups(default="1")
                ranges.setdefault(path, []).append(
                    (int(new_start), int(new_len), int(old_len))
                )
    return ranges


def _origin_line(hunks: list[tuple[int, int, int]], line: int) -> int | None:
    """Old-tree line number of the unchanged post-image `line`, or None when
    `line` was added or changed. `hunks` must come from a `-U0` diff, so every
    hunk line is a change and every line between hunks is unchanged.
    """
    shift = 0
    for new_start, new_len, old_len in hunks:
        if new_len and new_start <= line < new_start + new_len:
            return None
        if line <= (new_start + new_len - 1 if new_len else new_start):
            break
        shift += old_len - new_len
    return line + shift


def _pr_lines_new_since_review(
    reviewed_sha: str,
    head_sha: str,
    pr_base_sha: str | None,
    pr_lines: dict[str, set[int]],
) -> dict[str, set[int]] | None:
    """PR `+` lines whose text is unchanged since the review but that were not
    PR changes then, or None when the PR as reviewed cannot be compared.

    `reviewed_sha..head` cannot see these. Trunk changes `TIMEOUT=10` to
    `TIMEOUT=30`, then a restack conflict resolution, an amend, or a merge of
    trunk writes `TIMEOUT=10` back. The PR now reverts trunk on that line, but
    the reviewed tree had the same text, so the line is not in the diff since
    the review. A head line is returned when it maps to a line of the reviewed
    tree that the PR as reviewed did not add, i.e. that is not a `+` line of
    `_reviewed_fork_point(reviewed_sha, pr_base_sha)..reviewed_sha`.

    When the downstack branch was amended and reworded, that fork point falls
    back to the merge base, below the old downstack commits, and their lines
    count as reviewed: a line that the restack keeps from the old downstack is
    missed. When no fork point can be found, or git fails, returns None.
    """
    if reviewed_sha == head_sha:
        return {}
    try:
        reviewed_fork = None
        if pr_base_sha is not None and _ensure_commit_present(pr_base_sha):
            reviewed_fork = _reviewed_fork_point(reviewed_sha, pr_base_sha)
        if reviewed_fork is None:
            logger.warning(
                "No fork point for reviewed commit %s against PR base %s (base "
                "missing, not fetchable, or no merge base)",
                reviewed_sha,
                pr_base_sha,
            )
            return None
        reviewed_pr_lines = parse_changed_new_lines(
            _git_diff(reviewed_fork, reviewed_sha)
        )
        # `--no-renames`: a file renamed since the review maps as removed and
        # re-added, so none of its lines are taken as unchanged.
        hunks = _hunk_ranges(
            _run(
                ["git", "diff", "--no-renames", "-U0", f"{reviewed_sha}..{head_sha}"]
            ).stdout
        )
    except subprocess.CalledProcessError as exc:
        logger.warning(
            "Could not compare the PR with reviewed commit %s: %s",
            reviewed_sha,
            exc,
        )
        return None
    out: dict[str, set[int]] = {}
    for path, lines in pr_lines.items():
        reviewed = reviewed_pr_lines.get(path, set())
        file_hunks = hunks.get(path, [])
        new = {
            line
            for line in lines
            if (origin := _origin_line(file_hunks, line)) is not None
            and origin not in reviewed
        }
        if new:
            out[path] = new
    return out


def _changed_since_review(
    review_base_sha: str,
    head_sha: str,
    pr_base_sha: str | None,
    pr_lines: dict[str, set[int]],
) -> tuple[dict[str, set[int]], bool]:
    """Head lines that changed since the last review, in head coordinates, and
    whether the scope fell back to the full PR.

    The `+` lines of `review_base..head`, plus the PR lines that were not PR
    changes at the review (`_pr_lines_new_since_review`), which that diff
    cannot see. When the PR as reviewed cannot be compared, every PR line is
    added instead, so the round reviews the full PR and does not miss a line;
    the second value is then True. The caller narrows the result to the PR
    diff.
    """
    changed = parse_changed_new_lines(_git_diff(review_base_sha, head_sha))
    new_lines = _pr_lines_new_since_review(
        review_base_sha, head_sha, pr_base_sha, pr_lines
    )
    full_pr = new_lines is None
    if full_pr:
        logger.warning(
            "Keeping every PR line in scope: this incremental round reviews the full PR"
        )
    for path, lines in (pr_lines if new_lines is None else new_lines).items():
        changed.setdefault(path, set()).update(lines)
    return changed, full_pr


def _gh_pr_view(
    repo: str, pr_number: int, *, with_files: bool = False
) -> dict[str, Any]:
    result = _run(
        [
            "gh",
            "pr",
            "view",
            str(pr_number),
            "--repo",
            f"Faire/{repo}",
            "--json",
            f"{_VIEW_FIELDS},files" if with_files else _VIEW_FIELDS,
        ]
    )
    return json.loads(result.stdout)


def _gh_pr_diff(repo: str, pr_number: int) -> str:
    return _run(["gh", "pr", "diff", str(pr_number), "--repo", f"Faire/{repo}"]).stdout


def _pr_diff(base_sha: str, head_sha: str) -> tuple[str, list[str]]:
    """The whole-PR diff and its sorted changed paths, from local git.

    `<base>...<head>` diffs from `merge-base(base, head)`, the same diff GitHub
    shows for the PR. `gh pr diff` is not used because the API refuses diffs of
    more than 300 files, and `gh pr view --json files` truncates the file list.
    """
    for sha in (base_sha, head_sha):
        if not _ensure_commit_present(sha):
            raise RuntimeError(f"cannot fetch {sha} to diff the PR")
    commit_range = f"{base_sha}...{head_sha}"
    # Unquoted paths, as GitHub writes them: git otherwise octal-escapes
    # non-ASCII bytes, and those paths would match no file in the checkout.
    diff = _run(["git", "-c", "core.quotePath=false", "diff", commit_range]).stdout
    names = _run(["git", "diff", "-z", "--name-only", commit_range]).stdout
    return diff, sorted(name for name in names.split("\0") if name)


def _gh_paginate_array(path: str) -> list[dict[str, Any]]:
    """Run `gh api --paginate <path> -q '.[]'` and parse NDJSON output.

    `gh api --paginate` concatenates per-page JSON arrays back-to-back,
    which is not valid JSON. Using `-q '.[]'` unwraps each page's array
    into one JSON object per line, which we then parse line-by-line.
    """
    result = _run(["gh", "api", "--paginate", path, "-q", ".[]"])
    items: list[dict[str, Any]] = []
    for line in result.stdout.splitlines():
        line = line.strip()
        if not line:
            continue
        items.append(json.loads(line))
    return items


def _review_threads_page(
    repo: str, pr_number: int, cursor: str | None
) -> dict[str, Any]:
    argv = [
        "gh",
        "api",
        "graphql",
        "-F",
        "owner=Faire",
        "-F",
        f"name={repo}",
        "-F",
        f"number={pr_number}",
        "-f",
        f"query={_REVIEW_THREADS_QUERY}",
    ]
    if cursor is not None:
        argv += ["-f", f"endCursor={cursor}"]
    data = json.loads(_run(argv).stdout)
    return data["data"]["repository"]["pullRequest"]["reviewThreads"]


def _thread_comments_page(thread_id: str, cursor: str | None) -> dict[str, Any]:
    argv = [
        "gh",
        "api",
        "graphql",
        "-f",
        f"id={thread_id}",
        "-f",
        f"query={_THREAD_COMMENTS_QUERY}",
    ]
    if cursor is not None:
        argv += ["-f", f"endCursor={cursor}"]
    data = json.loads(_run(argv).stdout)
    return data["data"]["node"]["comments"]


def _fetch_remaining_thread_comments(thread: dict[str, Any]) -> None:
    """Follow a thread's nested `comments` pageInfo until every reply is held.

    The nested comments connection is fetched 25 at a time; threads longer
    than one page continue via `node(id:)` follow-up queries (~1 point each)
    so dedup and the unresolved gate always see the complete conversation,
    including the latest replies.
    """
    comments = thread.get("comments") or {}
    info = comments.get("pageInfo") or {}
    while info.get("hasNextPage"):
        page = _thread_comments_page(thread["id"], info.get("endCursor"))
        comments.setdefault("nodes", []).extend(page.get("nodes") or [])
        info = page.get("pageInfo") or {}


def _fetch_remaining_reactors(repo: str, comment: dict[str, Any]) -> None:
    """Refetch a comment's reactions over REST when any group was truncated.

    `reactors(first: 5)` covers the common case for free; a comment where any
    reaction group reports another page gets its full reactor set from the
    REST reactions API (separate rate-limit bucket, fully paginated), so
    `author_thumbs_down` can never miss the PR author's dismissal.
    """
    truncated = any(
        ((group.get("reactors") or {}).get("pageInfo") or {}).get("hasNextPage")
        for group in comment.get("reactionGroups") or []
    )
    if not truncated:
        return
    reactions = _gh_paginate_array(
        f"repos/Faire/{repo}/pulls/comments/{comment['databaseId']}/reactions"
    )
    by_content: dict[str, list[dict[str, Any]]] = {}
    for reaction in reactions:
        content = _REST_REACTION_TO_GRAPHQL.get(reaction.get("content"))
        login = (reaction.get("user") or {}).get("login")
        if content is None or login is None:
            continue
        by_content.setdefault(content, []).append({"login": login})
    comment["reactionGroups"] = [
        {"content": content, "reactors": {"nodes": nodes}}
        for content, nodes in by_content.items()
    ]


def _gh_pr_review_threads(repo: str, pr_number: int) -> list[dict[str, Any]]:
    """Paginated GraphQL fetch of review threads with per-comment `outdated`.

    GraphQL is preferred over `repos/.../pulls/{n}/comments` because
    `PullRequestReviewComment.outdated` is the authoritative outdated
    signal — REST only exposes `position == null` as a heuristic, which
    diverges from the UI for file-level comments and newer comments where
    `position` is being closed down in favor of `line`. Also carries
    thread `isResolved`, per-comment `replyTo`, and reaction groups so
    downstream stages can exclude already-dismissed threads from the
    unresolved approval gate without dropping them from dedup (CREV-133).

    Pagination is complete at every level: threads via the outer cursor,
    per-thread comment overflow via `_fetch_remaining_thread_comments`, and
    per-comment reactor overflow via `_fetch_remaining_reactors`.
    """
    threads: list[dict[str, Any]] = []
    cursor: str | None = None
    while True:
        connection = _review_threads_page(repo, pr_number, cursor)
        for thread in connection.get("nodes") or []:
            _fetch_remaining_thread_comments(thread)
            for comment in (thread.get("comments") or {}).get("nodes") or []:
                _fetch_remaining_reactors(repo, comment)
            threads.append(thread)
        info = connection.get("pageInfo") or {}
        if not info.get("hasNextPage"):
            return threads
        cursor = info.get("endCursor")


def _gh_pr_issue_comments(repo: str, pr_number: int) -> list[dict[str, Any]]:
    return _gh_paginate_array(f"repos/Faire/{repo}/issues/{pr_number}/comments")


def _gh_pr_reviews(repo: str, pr_number: int) -> list[dict[str, Any]]:
    """Review events on the PR (each carries `commit_id` and `submitted_at`)."""
    return _gh_paginate_array(f"repos/Faire/{repo}/pulls/{pr_number}/reviews")


def _gh_has_review_comments_since(repo: str, pr_number: int, since: str) -> bool:
    """True when any inline review comment was created/edited at/after `since`.

    Cheap probe for the review-threads cache. Unlike the GraphQL `reviewThreads`
    pager, the REST review-comments list supports `since`, and it draws from a
    separate rate-limit bucket, so one page of size one is enough to detect
    thread activity without paging GraphQL.
    """
    result = _run(
        [
            "gh",
            "api",
            f"repos/Faire/{repo}/pulls/{pr_number}/comments"
            f"?since={since}&sort=updated&direction=desc&per_page=1",
            "-q",
            ".[].updated_at",
        ]
    )
    return bool(result.stdout.strip())


def _resolve_review_threads(
    repo: str,
    pr_number: int,
    head_sha: str,
    cache_dir: Path | None,
    cache_ttl_seconds: int,
    now_iso: str,
) -> review_threads_cache.ResolvedThreads:
    """Fetch review threads, reusing a cached baseline when FAIRE_REVIEW_CACHE_DIR
    is configured. With no cache dir this is exactly `_gh_pr_review_threads`."""
    if cache_dir is None:
        return review_threads_cache.ResolvedThreads(
            _gh_pr_review_threads(repo, pr_number),
            review_threads_cache.CacheOutcome(
                outcome=review_threads_cache.OUTCOME_DISABLED,
                reason="",
                age_seconds=-1,
            ),
        )
    return review_threads_cache.resolve_review_threads(
        repo,
        pr_number,
        head_sha,
        cache_dir=cache_dir,
        fetch_threads=lambda: _gh_pr_review_threads(repo, pr_number),
        probe_new_comments_since=lambda since: _gh_has_review_comments_since(
            repo, pr_number, since
        ),
        now_iso=now_iso,
        ttl_seconds=cache_ttl_seconds,
    )


def _parse_iso8601(value: Any) -> datetime.datetime | None:
    """Parse a GitHub ISO-8601 timestamp (e.g. `2026-06-17T17:54:54Z`)."""
    if not isinstance(value, str) or not value:
        return None
    try:
        return datetime.datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None


def parse_reemit_kind(body: str) -> TraceKind | None:
    """Return the re-emission kind marker value, or None."""
    for line in body.splitlines():
        stripped = line.strip()
        if stripped.startswith(REEMIT_KIND_PREFIX) and stripped.endswith(")"):
            kind = stripped[len(REEMIT_KIND_PREFIX) : -1].strip()
            if kind in {"approval", "findings", "withhold"}:
                return kind
    return None


TraceSource = Literal["review", "issue_comment"]


class SelfReviewTrace(TypedDict):
    timestamp: datetime.datetime
    sha: str
    kind: TraceKind
    source: TraceSource
    url: str | None
    source_id: int | str | None


# Explicit ranks so timestamp ties break across GitHub ID namespaces without
# relying on accidental string order (`"issue_comment"` < `"review"` lexically).
_SOURCE_RANK: dict[str, int] = {"review": 0, "issue_comment": 1}


def _source_id_tiebreak(source_id: int | str | None) -> tuple[int, int | str]:
    """Normalize `source_id` for lexicographic comparison under `max()`.

    Missing IDs sort lowest so identifiable traces win timestamp ties. Int and
    str IDs are segregated so mixed types remain comparable.
    """
    if isinstance(source_id, int):
        return (2, source_id)
    if isinstance(source_id, str) and source_id:
        return (1, source_id)
    return (0, 0)


def trace_recency_key(
    trace: SelfReviewTrace,
) -> tuple[datetime.datetime, int, tuple[int, int | str], str]:
    """Stable newest-wins ordering for Faire Review traces.

    Used identically for newest-overall and newest-matching selection:

    1. `timestamp` (primary; newer wins)
    2. `source` namespace rank — `issue_comment` (1) > `review` (0). Review IDs
       and issue-comment IDs are distinct GitHub namespaces, so source must
       precede `source_id` or equal numeric IDs could collide.
    3. `source_id` within that namespace (higher ID wins; missing IDs last)
    4. `kind` — final deterministic discriminator (`approval` / `findings` /
       `withhold`)
    """
    return (
        trace["timestamp"],
        _SOURCE_RANK.get(trace["source"], -1),
        _source_id_tiebreak(trace["source_id"]),
        trace["kind"],
    )


def _self_review_traces(
    reviews: list[dict[str, Any]],
    issue_comments: list[dict[str, Any]],
) -> list[SelfReviewTrace]:
    """Trusted Faire Review states with timestamp, SHA, kind, and source URL.

    Covers approval and findings reviews (body signatures + App author + HMAC
    when configured; dismissed approvals still count as historical approval
    state), withhold issue comments, and deterministic same-head re-emission
    comments. Spoofed bodies by non-bot authors, and bot comments whose HMAC
    is missing or invalid once the secret is set, are ignored (CREV-223).
    """
    traces: list[SelfReviewTrace] = []
    for review in reviews:
        if not _is_faire_review_author(review):
            continue
        body = review.get("body")
        if is_approval_review_body(body):
            kind: TraceKind = "approval"
        elif is_findings_review_body(body):
            kind = "findings"
        else:
            continue
        sha = review.get("commit_id")
        ts = _parse_iso8601(review.get("submitted_at"))
        if not isinstance(sha, str) or not sha or ts is None:
            continue
        url = review.get("html_url")
        traces.append(
            {
                "timestamp": ts,
                "sha": sha,
                "kind": kind,
                "source": "review",
                "url": url if isinstance(url, str) and url else None,
                "source_id": review.get("id"),
            }
        )
    for comment in issue_comments:
        if not _is_faire_review_author(comment):
            continue
        body = comment.get("body")
        if not isinstance(body, str):
            continue
        if not is_trusted_body(body):
            continue
        sha = parse_reviewed_sha_marker(body)
        ts = _parse_iso8601(comment.get("updated_at") or comment.get("created_at"))
        if not sha or ts is None:
            continue
        if REEMIT_MARKER in body:
            kind = parse_reemit_kind(body) or "findings"
        elif BLOCKED_EXTERNAL_MARKER in body:
            kind = "withhold"
        else:
            continue
        url = comment.get("html_url")
        traces.append(
            {
                "timestamp": ts,
                "sha": sha,
                "kind": kind,
                "source": "issue_comment",
                "url": url if isinstance(url, str) and url else None,
                "source_id": comment.get("id"),
            }
        )
    return traces


def resolve_same_head_decision(
    traces: list[SelfReviewTrace], head_sha: str
) -> tuple[bool, bool, dict[str, Any] | None]:
    """Decide same-head no-op vs deterministic re-emission.

    Returns `(already_reviewed, needs_reemission, same_head_reemit)`.
    - No matching head trace → full pipeline.
    - Matching head trace is the newest overall Faire Review state → no-op.
    - Matching head trace is older than a newer Faire Review state → re-emit.

    Newest selection uses `trace_recency_key` for both matching and overall so
    timestamp ties resolve identically.
    """
    matching = [t for t in traces if t["sha"] == head_sha]
    if not matching:
        return False, False, None
    newest_matching = max(matching, key=trace_recency_key)
    newest_overall = max(traces, key=trace_recency_key)
    if trace_recency_key(newest_matching) >= trace_recency_key(newest_overall):
        return True, False, None
    return (
        True,
        True,
        {
            "kind": newest_matching["kind"],
            "head_sha": head_sha,
            "parent_url": newest_matching["url"],
        },
    )


def resolve_incremental_base(
    prev_reviewed_sha: str, head_sha: str, pr_base_sha: str | None = None
) -> str | None:
    """Base to scope a review to, given the SHA faire-review last reviewed.

    Public entrypoint over the incremental-anchor logic so callers — the
    orchestrator here, and the improve-faire-review eval/skill — share one
    implementation instead of reaching into private helpers. Returns
    `prev_reviewed_sha` when it is still an ancestor of `head_sha`, or after a
    rebase/force-push that `git patch-id` shows carries new work (an amend, a
    new commit); `head_sha` itself for a pure restack — an empty window; or
    None when no usable anchor exists and the caller should review the full PR
    diff. When the PR base moved since the review (a restack onto a newer
    trunk, or trunk merged into the branch), a returned `prev_reviewed_sha` is
    replaced by its replay onto the current base when that replay is clean; see
    `_replay_onto_current_base`. That SHA is a local commit, not on GitHub.

    `pr_base_sha` is the PR's current base SHA. It bounds the rebase path to the
    commits the PR owns; see `_rebase_aware_base`. Omitting it disables that
    path (None, i.e. full-PR fallback) rather than letting the walk run on an
    unsafe boundary, so callers that can supply a base must supply one.

    Runs git against the current working directory. The rebase path fetches an
    orphaned `prev_reviewed_sha` (and `pr_base_sha`) itself; the ancestor
    fast-path assumes `prev_reviewed_sha` is already reachable (true in PR mode:
    `checkout_pr`'s pull-ref fetch brings the PR head's full ancestry).
    """
    if _git_is_ancestor(prev_reviewed_sha, head_sha):
        anchor: str | None = prev_reviewed_sha
    else:
        anchor = _rebase_aware_base(prev_reviewed_sha, head_sha, pr_base_sha)
    if anchor is None or anchor == head_sha or pr_base_sha is None:
        return anchor
    return _replay_onto_current_base(anchor, head_sha, pr_base_sha) or anchor


def _resolve_review_base_from_traces(
    traces: list[SelfReviewTrace], head_sha: str, pr_base_sha: str | None
) -> str | None:
    """Resolve the incremental review base from already-collected self-traces."""
    if not traces:
        return None
    candidate = max(traces, key=trace_recency_key)
    return resolve_incremental_base(candidate["sha"], head_sha, pr_base_sha)


def _single_merge_base(a: str, b: str) -> str | None:
    """The merge base of `a` and `b`, or None when there is none or several."""
    result = _run_unchecked(["git", "merge-base", "--all", a, b])
    bases = result.stdout.split()
    return bases[0] if result.returncode == 0 and len(bases) == 1 else None


def _tree(commit: str) -> str:
    return _run(["git", "rev-parse", f"{commit}^{{tree}}"]).stdout.strip()


def head_tree_is_reviewed_replay(
    reviewed_sha: str, head_sha: str, pr_base_sha: str
) -> bool:
    """True when head's tree is exactly the reviewed PR changes on head's base.

    The reviewed changes are `merge-base(reviewed_sha, pr_base_sha)..reviewed_sha`.
    When head sits on the same fork point, the trees must be equal. When head
    sits on a newer fork point, `git merge-tree` replays the reviewed changes
    onto it, and the replay must merge without a conflict and give exactly
    `head^{tree}`. Trees compare every byte, file mode and whitespace change.

    This proves equal content only. It does not prove that the reviewed changes
    still work with base changes they were not reviewed against.

    Returns False when anything is uncertain: a commit that cannot be fetched,
    no single merge base on either side, a reviewed fork point that head's fork
    point does not contain, a sign that the base was rewritten since the
    review (`_reviewed_fork_point` finds a rewritten twin), a conflict, a git
    error, or a git older than 2.40 without `merge-tree --merge-base`.
    """
    try:
        for sha in (reviewed_sha, head_sha, pr_base_sha):
            if not _ensure_commit_present(sha):
                return False
        reviewed_fork = _single_merge_base(reviewed_sha, pr_base_sha)
        current_fork = _single_merge_base(pr_base_sha, head_sha)
        if reviewed_fork is None or current_fork is None:
            return False
        if _reviewed_fork_point(reviewed_sha, pr_base_sha) != reviewed_fork:
            return False
        if not _git_is_ancestor(reviewed_fork, current_fork):
            return False
        head_tree = _tree(head_sha)
        if reviewed_fork == current_fork:
            return _tree(reviewed_sha) == head_tree
        merged = subprocess.run(  # nosec B603 B607
            [
                "git",
                "merge-tree",
                "--write-tree",
                f"--merge-base={reviewed_fork}",
                current_fork,
                reviewed_sha,
            ],
            check=False,
            text=True,
            encoding="utf-8",
            errors="replace",
            capture_output=True,
        )
        replayed = merged.stdout.split()
        return merged.returncode == 0 and bool(replayed) and replayed[0] == head_tree
    except (subprocess.CalledProcessError, OSError) as exc:
        logger.warning(
            "Could not compare head %s with reviewed commit %s: %s",
            head_sha,
            reviewed_sha,
            exc,
        )
        return False


def _commit_time(sha: str) -> datetime.datetime:
    seconds = int(_run(["git", "show", "-s", "--format=%ct", sha]).stdout.strip())
    return datetime.datetime.fromtimestamp(seconds, tz=datetime.UTC)


def _base_changed_since(repo: str, pr_number: int, since: datetime.datetime) -> bool:
    """True when the PR's base branch was changed or force-pushed at or after
    `since`, or when an event time cannot be read.

    After such a change, the base the review saw may not be an ancestor of the
    current base, so `merge-base(reviewed, base)` can sit below commits that
    were base history at the review and are PR changes now. Raises on a `gh`
    or response-shape error.
    """
    data = json.loads(
        _run(
            [
                "gh",
                "api",
                "graphql",
                "-F",
                "owner=Faire",
                "-F",
                f"name={repo}",
                "-F",
                f"number={pr_number}",
                "-f",
                f"query={_BASE_CHANGE_EVENTS_QUERY}",
            ]
        ).stdout
    )
    nodes = data["data"]["repository"]["pullRequest"]["timelineItems"]["nodes"]
    for node in nodes:
        created = _parse_iso8601((node or {}).get("createdAt"))
        if created is None or created >= since:
            return True
    return False


def resolve_rebase_of_reviewed(
    traces: list[SelfReviewTrace],
    head_sha: str,
    pr_base_sha: str | None,
    *,
    repo: str,
    pr_number: int,
    run_mode: str,
    requested_by: str | None,
) -> str | None:
    """The reviewed SHA whose content head proves to carry unchanged, or None.

    Only for an automatic run (`REBASE_SKIP_RUN_MODES`, no `/review`
    requester) whose head has no trace of its own. The baseline is the newest
    trusted Faire Review state, the same one the incremental review anchors
    on: a run that failed or was cancelled posted no state, so it never moves
    the baseline. Head must pass `head_tree_is_reviewed_replay`, and the PR
    base branch must not have been changed or force-pushed since the reviewed
    commit was created (`_base_changed_since`). Any error means None, and the
    run reviews as before.
    """
    if run_mode not in REBASE_SKIP_RUN_MODES or not traces or pr_base_sha is None:
        return None
    if requested_by:
        logger.info(
            "Review requested by %s; not checking for a pure rebase", requested_by
        )
        return None
    reviewed_sha = max(traces, key=trace_recency_key)["sha"]
    if reviewed_sha == head_sha:
        return None
    if not head_tree_is_reviewed_replay(reviewed_sha, head_sha, pr_base_sha):
        return None
    try:
        since = _commit_time(reviewed_sha) - _BASE_CHANGE_CLOCK_SKEW
        if _base_changed_since(repo, pr_number, since):
            logger.info(
                "Head %s matches reviewed commit %s, but the PR base branch "
                "changed since the review; reviewing",
                head_sha,
                reviewed_sha,
            )
            return None
    except (
        subprocess.CalledProcessError,
        OSError,
        ValueError,
        KeyError,
        TypeError,
    ) as exc:
        logger.warning("Could not read the PR base branch history: %s", exc)
        return None
    logger.info(
        "Head %s carries reviewed commit %s's changes unchanged on the current "
        "base; skipping the review",
        head_sha,
        reviewed_sha,
    )
    return reviewed_sha


def _build_comments(
    review_threads: list[dict[str, Any]],
    issue_comments: list[dict[str, Any]],
    *,
    pr_author: str | None = None,
    stack_dedup_pool: dict[str, Any] | None = None,
) -> dict[str, Any]:
    review_comments: list[dict[str, Any]] = []
    for thread in review_threads:
        subject_type_raw = thread.get("subjectType")
        subject_type = subject_type_raw.lower() if subject_type_raw else None
        is_resolved = bool(thread.get("isResolved", False))
        # A thread on deleted lines (GitHub's red side) numbers `line` in the
        # file before the PR, like a `side: "LEFT"` finding. Only that case is
        # marked, the same way findings are.
        left_side = thread.get("diffSide") == "LEFT"
        for c in (thread.get("comments") or {}).get("nodes") or []:
            reply_to = c.get("replyTo") or {}
            review_comments.append(
                {
                    **({"side": "LEFT"} if left_side else {}),
                    "id": c.get("databaseId"),
                    "url": c.get("url"),
                    "path": c.get("path"),
                    "line": c.get("line"),
                    "original_line": c.get("originalLine"),
                    "body": c.get("body", ""),
                    "author": (c.get("author") or {}).get("login"),
                    # GraphQL returns GitHub App actors with the bare slug
                    # (`dependabot`, not `dependabot[bot]`), so the login
                    # alone can't tell a bot from a person. `__typename ==
                    # "Bot"` is the authoritative signal; consumers that
                    # classify authors (stage_pr_comments) key off this.
                    "author_is_bot": (c.get("author") or {}).get("__typename") == "Bot",
                    "outdated": bool(c.get("outdated", False)),
                    "subject_type": subject_type,
                    # Thread-level resolution applied to every comment in the
                    # thread (root + replies) so flattened consumers still see
                    # GitHub's authoritative resolved state (CREV-133).
                    "is_resolved": is_resolved,
                    "in_reply_to_id": reply_to.get("databaseId"),
                    # PR-author THUMBS_DOWN only — bot-seeded 👎 never dismiss.
                    "author_thumbs_down": pr_author_has_thumbs_down(
                        c.get("reactionGroups"),
                        pr_author=pr_author,
                    ),
                }
            )
    # Exclude faire-review's own top-level summary comments. They are posted
    # as ordinary issue comments but are NOT reviewer feedback, and dedup
    # compares finding text against issue-comment bodies — an ungated
    # summary mentioning a theme/caveat could otherwise suppress a real
    # finding, which summaries must never do.
    #
    # Also exclude Linear bot comments (linkbacks, parent/epic completeness
    # notes). Those are tracking status, not code-review concerns; leaving
    # them in lets check_unresolved_comments treat them as blocking and
    # withhold approval incorrectly (CREV-103). Author-only — never drop a
    # human comment based on body text.
    #
    # Also exclude bot-authored Codeless Tests / CLCI impact reports (tables
    # changed, schema advisories). Those are informational CI output, not
    # review feedback; leaving them in lets check_unresolved_comments treat
    # them as blocking and withhold approval incorrectly (CREV-329). Requires
    # both a bot author and a stable CLCI/Codeless body marker.
    #
    # Also exclude the shared-eng validation workflows' advisory "Skill Review"
    # / "Agent Review" / "Agent Package Review" comments. They are explicitly
    # not required to merge, but check_unresolved_comments read their
    # suggestions as reviewer feedback and approval was withheld over them
    # (CREV-377). Requires both a bot author and a workflow-owned marker.
    #
    # Also exclude PR Bot comments (FSR reviewer-request notices, iOS proto
    # enum `unknown` notices). PR Bot's own "Fairely specific requirements"
    # check already enforces FSR approvals; leaving the notices in let
    # check_unresolved_comments treat them as open concerns and withhold
    # approval (Faire/backend#316383, Faire/ios#43574). Author-only: PR Bot's
    # App logins and its exact `faire-pr-bot` machine-user login.
    #
    # Also exclude Samurai's "Agent sessions" status comment: the exact
    # `faire-samurai` login and the `samurai-pr-status` marker are both
    # required.
    issue_out = [
        {
            "id": c.get("id"),
            "url": c.get("html_url"),
            "body": c.get("body", ""),
            "author": (c.get("user") or {}).get("login"),
            # REST `user.type` is "Bot" for GitHub App installations.
            "author_is_bot": (c.get("user") or {}).get("type") == "Bot",
        }
        for c in issue_comments
        if not is_summary_comment(c.get("body", ""))
        and not is_linear_bot((c.get("user") or {}).get("login"))
        and not is_impact_only_bot_issue_comment(
            (c.get("user") or {}).get("login"),
            c.get("body", ""),
        )
        and not is_advisory_review_bot_comment(
            (c.get("user") or {}).get("login"),
            c.get("body", ""),
        )
        and not is_pr_bot_comment_author((c.get("user") or {}).get("login"))
        and not is_samurai_status_comment(
            (c.get("user") or {}).get("login"),
            c.get("body", ""),
        )
    ]
    payload = {
        "review_comments": review_comments,
        "issue_comments": issue_out,
    }
    # Deterministic stage inputs: `unresolved_gate` omits resolved /
    # author-dismissed review comments so check_unresolved_comments cannot
    # re-open them (CREV-133), and flags the PR author's own comments
    # non-blocking rather than deleting them (CREV-377) so their "fixed" /
    # "intentional" answers can still close a reviewer's concern. `dedup_pool`
    # drops author comments entirely: one must never suppress a current-run
    # finding, since it cannot block on its own.
    payload = with_derived_slices(
        payload, pr_author=pr_author, stack_dedup_pool=stack_dedup_pool
    )
    return payload


def _utc_now_iso_z() -> str:
    """Clock seam — tests monkeypatch this to pin `fetched_at`."""
    return datetime.datetime.now(datetime.UTC).strftime("%Y-%m-%dT%H:%M:%SZ")


def _head_repo_full_name(view: dict[str, Any]) -> str | None:
    """Return `<owner>/<name>` for the PR's head repository, or None.

    Cross-repo (forked) PRs have a different head repository than the
    base; the Cursor swarm-mode payload uses `head.repo.full_name`
    rather than the base repo name to match the existing
    `Faire/actions/.github/workflows/codex-review.yml` contract.
    """
    head_owner = view.get("headRepositoryOwner") or {}
    head_repo = view.get("headRepository") or {}
    owner_login = head_owner.get("login")
    repo_name = head_repo.get("name")
    if not owner_login or not repo_name:
        return None
    return f"{owner_login}/{repo_name}"


def _label_names(view: dict[str, Any]) -> list[str]:
    """Flatten the `labels` array to a list of label names.

    `gh pr view --json labels` returns objects with `id`, `name`,
    `description`, `color` — downstream consumers (cursor-fork detection
    in swarm mode) only care about the names, so flatten here for a
    stable, minimal contract on `pr_summary.json`.
    """
    labels = view.get("labels") or []
    return [
        label["name"]
        for label in labels
        if isinstance(label, dict) and isinstance(label.get("name"), str)
    ]


def _build_summary(view: dict[str, Any]) -> dict[str, Any]:
    author = view.get("author") or {}
    return {
        "number": view["number"],
        "title": view["title"],
        "author": author.get("login"),
        "state": view["state"],
        "url": view["url"],
        "body": view.get("body"),
        "base_ref": view["baseRefName"],
        "base_sha": view["baseRefOid"],
        "head_ref": view["headRefName"],
        "head_sha": view["headRefOid"],
        "head_repo_full_name": _head_repo_full_name(view),
        "is_draft": bool(view.get("isDraft", False)),
        "labels": _label_names(view),
        "changed_files_count": view["changedFiles"],
        "additions": view["additions"],
        "deletions": view["deletions"],
        "commit_count": len(view.get("commits") or []),
        # The PR's commit SHAs, oldest first. `fetch_local_findings` matches
        # local faire-review runs on them (CREV-540).
        "commit_shas": _commit_shas(view),
        "fetched_at": _utc_now_iso_z(),
    }


def _commit_shas(view: dict[str, Any]) -> list[str]:
    return [
        commit["oid"]
        for commit in view.get("commits") or []
        if isinstance(commit, dict) and isinstance(commit.get("oid"), str)
    ]


def _write_file(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def fetch(
    repo: str,
    pr_number: int,
    diff_out: Path,
    changed_files_out: Path,
    summary_out: Path,
    comments_out: Path,
    changed_lines_out: Path | None = None,
    prior_summaries_out: Path | None = None,
    review_base_files_out: Path | None = None,
    pr_full_diff_out: Path | None = None,
    pr_base_files_out: Path | None = None,
    *,
    cache_dir: Path | None = None,
    cache_ttl_seconds: int = review_threads_cache.DEFAULT_TTL_SECONDS,
    diff_source: str = "git",
    stack_dedup: bool = False,
    run_mode: str = "local",
    requested_by: str | None = None,
) -> dict[str, Any]:
    from_gh = diff_source == "gh"
    view = _gh_pr_view(repo, pr_number, with_files=from_gh)
    head_sha = view["headRefOid"]
    issue_comments = _gh_pr_issue_comments(repo, pr_number)
    reviews = _gh_pr_reviews(repo, pr_number)
    traces = _self_review_traces(reviews, issue_comments)
    already_reviewed, needs_reemission, same_head_reemit = resolve_same_head_decision(
        traces, head_sha
    )
    # `already_reviewed`/`needs_reemission` are decided from `reviews`/
    # `issue_comments` alone, so both are known before the review-threads fetch
    # below. The orchestrator runs `check_unresolved_comments`/`approve_pr` off
    # this call's `unresolved_gate` (thread `isResolved`) whenever
    # `already_reviewed and not needs_reemission` — the "I replied/resolved,
    # review me again" same-head path this exists for — so that decision must
    # not settle for a cached baseline that can be stale for up to
    # `cache_ttl_seconds`: GitHub gives no comment-creation signal for a thread
    # being marked resolved (or reopened) without a new comment, so the cache's
    # cheap REST probe cannot detect that change. A full-review run, or the
    # `needs_reemission` branch (which reposts a historical decision and never
    # reads `unresolved_gate`), keep using the cache as before.
    bypass_thread_cache = already_reviewed and not needs_reemission
    review_threads, cache_outcome = _resolve_review_threads(
        repo,
        pr_number,
        head_sha,
        None if bypass_thread_cache else cache_dir,
        cache_ttl_seconds,
        _utc_now_iso_z(),
    )
    pr_base_sha = view.get("baseRefOid") or None
    rebase_of_reviewed_sha = (
        None
        if already_reviewed
        else resolve_rebase_of_reviewed(
            traces,
            head_sha,
            pr_base_sha,
            repo=repo,
            pr_number=pr_number,
            run_mode=run_mode,
            requested_by=requested_by,
        )
    )
    review_base_sha = _resolve_review_base_from_traces(traces, head_sha, pr_base_sha)
    if from_gh:
        pr_diff = _gh_pr_diff(repo, pr_number)
        pr_changed_paths = sorted(f["path"] for f in (view.get("files") or []))
    else:
        pr_diff, pr_changed_paths = _pr_diff(view["baseRefOid"], head_sha)
    pr_changed_lines = parse_changed_new_lines(pr_diff)
    pr_deleted_lines = parse_deleted_old_lines(pr_diff)
    if review_base_sha is not None:
        # Scope to the authoritative PR diff, narrowed to the hunks that changed
        # since the last review. Filtering the PR diff (rather than the raw
        # `review_base..head` diff) keeps upstream commits merged into the branch
        # and reverted lines out of scope — they aren't part of the PR diff.
        # Retained hunks may still include unchanged-since-last-review `+` lines
        # as reviewer context; `changed_lines` is the true incremental set used
        # by `merge_findings` for deterministic anchoring.
        changed_since_review, review_scope_full_pr = _changed_since_review(
            review_base_sha, head_sha, pr_base_sha, pr_changed_lines
        )
        changed_lines = intersect_changed_lines(changed_since_review, pr_changed_lines)
        deleted_since_review = (
            None
            if review_scope_full_pr
            else _deleted_since_review(
                review_base_sha, head_sha, pr_base_sha, pr_deleted_lines
            )
        )
        deleted_lines = (
            pr_deleted_lines if deleted_since_review is None else deleted_since_review
        )
        diff, changed_paths = _filter_diff_to_lines(
            pr_diff, changed_since_review, deleted_lines
        )
        effective_base_sha = review_base_sha
    else:
        review_scope_full_pr = False
        diff = pr_diff
        changed_paths = pr_changed_paths
        changed_lines = pr_changed_lines
        deleted_lines = pr_deleted_lines
        effective_base_sha = view["baseRefOid"]

    review_base_on_old_base = review_base_sha is not None and _anchor_on_old_base(
        review_base_sha, head_sha, pr_base_sha
    )
    if review_base_on_old_base:
        logger.warning(
            "Review base %s sits on an older PR base than head %s; the review "
            "prompts will not point agents at files there",
            review_base_sha,
            head_sha,
        )

    summary = _build_summary(view)
    summary["review_base_sha"] = effective_base_sha
    summary["review_base_on_old_base"] = review_base_on_old_base
    summary["review_scope_full_pr"] = review_scope_full_pr
    summary["already_reviewed"] = already_reviewed
    summary["needs_reemission"] = needs_reemission
    summary["same_head_reemit"] = same_head_reemit
    summary["rebase_of_reviewed"] = rebase_of_reviewed_sha is not None
    summary["rebase_of_reviewed_sha"] = rebase_of_reviewed_sha or ""
    pr_author = summary.get("author")
    if not isinstance(pr_author, str):
        pr_author = None
    # Only the dedup stage reads the stack pool, and it does not run when
    # `already_reviewed`, so skip the extra API calls then.
    stack_pool = (
        stack_comments.fetch_stack_dedup_pool(repo, pr_number, summary["commit_shas"])
        if stack_dedup and not already_reviewed
        else stack_comments.empty_pool()
    )

    _write_file(diff_out, diff)
    _write_file(changed_files_out, "\n".join(changed_paths) + "\n")
    if changed_lines_out is not None:
        _write_file(
            changed_lines_out, serialize_changed_lines(changed_lines, deleted_lines)
        )
    _write_file(summary_out, json.dumps(summary, indent=2) + "\n")
    comments = _build_comments(
        review_threads,
        issue_comments,
        pr_author=pr_author,
        stack_dedup_pool=stack_pool,
    )
    _write_file(comments_out, json.dumps(comments, indent=2) + "\n")
    if prior_summaries_out is not None:
        _write_file(
            prior_summaries_out,
            json.dumps({"summaries": prior_summaries(issue_comments)}, indent=2) + "\n",
        )
    # `pr_full.diff`, `review_base/` and `pr_base/` are optional evidence for
    # the review agents: a failure to write them is logged and never fails
    # this step, so the review still runs without them.
    if pr_full_diff_out is not None:
        write_text_or_skip(pr_full_diff_out, pr_diff)
    # `already_reviewed` skips every step that reads `review_base/` or
    # `pr_base/` (the model review chain and `grade_finding`), so they are
    # not staged then. A `None` snapshot still clears each directory, so no
    # stale copy from an earlier run stays.
    staged: StageResult = {"staged": 0, "skipped": 0}
    if review_base_files_out is not None:
        staged = stage_snapshot_or_skip(
            review_base_files_out,
            None if review_base_on_old_base or already_reviewed else review_base_sha,
            changed_paths,
            head_sha,
        )
    pr_base_staged: StageResult = {"staged": 0, "skipped": 0}
    if pr_base_files_out is not None:
        merge_base = (
            _git_merge_base(pr_base_sha, head_sha)
            if pr_base_sha and not already_reviewed
            else None
        )
        pr_base_staged = stage_snapshot_or_skip(
            pr_base_files_out, merge_base, pr_changed_paths, head_sha
        )
    return {
        "already_reviewed": already_reviewed,
        "needs_reemission": needs_reemission,
        "rebase_of_reviewed": rebase_of_reviewed_sha is not None,
        "rebase_of_reviewed_sha": rebase_of_reviewed_sha or "",
        "incremental_review": review_base_sha is not None,
        "review_base_sha": effective_base_sha,
        "review_base_on_old_base": review_base_on_old_base,
        "review_scope_full_pr": review_scope_full_pr,
        "review_base_files_staged": staged["staged"],
        "review_base_files_skipped": staged["skipped"],
        "pr_base_files_staged": pr_base_staged["staged"],
        "pr_base_files_skipped": pr_base_staged["skipped"],
        "head_sha": head_sha,
        "review_threads_cache_outcome": cache_outcome["outcome"],
        "review_threads_cache_reason": cache_outcome["reason"],
        "review_threads_cache_age_seconds": cache_outcome["age_seconds"],
        "blocking_eligible_count": blocking_eligible_count(comments["unresolved_gate"]),
        "stack_source_prs": len(stack_pool["source_prs"]),
        "stack_dedup_comments": len(stack_pool["review_comments"]),
    }


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr-number", required=True, type=_pr_number_arg)
    parser.add_argument("--diff-out", required=True, type=Path)
    parser.add_argument("--changed-files-out", required=True, type=Path)
    parser.add_argument(
        "--changed-lines-out",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path for changed_lines.json. Written when provided; "
            "omitted for external/manual callers that only need the legacy "
            "four artifacts."
        ),
    )
    parser.add_argument("--summary-out", required=True, type=Path)
    parser.add_argument("--comments-out", required=True, type=Path)
    parser.add_argument(
        "--prior-summaries-out",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional path for prior_summaries.json: the current text of each "
            "skill's faire-review summary comment."
        ),
    )
    parser.add_argument(
        "--review-base-files-out",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional directory, always cleared. In an incremental round it "
            "holds each changed file as it was at the review base."
        ),
    )
    parser.add_argument(
        "--pr-full-diff-out",
        required=False,
        type=Path,
        default=None,
        help="Optional path for the unfiltered whole-PR diff.",
    )
    parser.add_argument(
        "--pr-base-files-out",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional directory, always cleared. It holds each file the PR "
            "changed as it was at the merge base of the PR base and head."
        ),
    )
    parser.add_argument(
        "--diff-source",
        choices=("git", "gh"),
        default="git",
        help=(
            "Where the whole-PR diff comes from. `git` (default) runs "
            "`git diff <base>...<head>` in the working directory and needs a "
            "checkout of the repo. `gh` uses `gh pr diff` and needs no checkout, "
            "but GitHub refuses diffs of more than 300 files."
        ),
    )
    parser.add_argument(
        "--stack-dedup",
        choices=("on", "off"),
        default="off",
        help=(
            "`on` fetches the Faire Review findings already posted on this PR's "
            "stack ancestors into `stack_dedup_pool` so dedup can suppress "
            "repeats. Costs one small GraphQL call per ancestor plus REST calls."
        ),
    )
    parser.add_argument(
        "--run-mode",
        default="local",
        help=(
            "Orchestrator run mode. Only automatic modes (production, swarm, "
            "shadow) can report `rebase_of_reviewed`."
        ),
    )
    return parser.parse_args(argv)


def _resolve_cache_config() -> tuple[Path | None, int]:
    """Read the review-threads cache config from the environment.

    FAIRE_REVIEW_CACHE_DIR is exported by the Buildkite orchestrator (the dir
    the cache plugin restores/saves). Unset -> caching disabled, so the fetch
    behaves exactly as before. FAIRE_REVIEW_CACHE_TTL_SECONDS overrides the
    safety-valve interval that forces a periodic full refresh.
    """
    raw_dir = os.environ.get("FAIRE_REVIEW_CACHE_DIR")
    cache_dir = Path(raw_dir) if raw_dir else None
    ttl_seconds = review_threads_cache.DEFAULT_TTL_SECONDS
    raw_ttl = os.environ.get("FAIRE_REVIEW_CACHE_TTL_SECONDS")
    if raw_ttl:
        try:
            parsed = int(raw_ttl)
        except ValueError:
            logger.warning(
                "Invalid FAIRE_REVIEW_CACHE_TTL_SECONDS=%r; using default %ds",
                raw_ttl,
                ttl_seconds,
            )
        else:
            if parsed > 0:
                ttl_seconds = parsed
    return cache_dir, ttl_seconds


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    cache_dir, cache_ttl_seconds = _resolve_cache_config()
    try:
        summary = fetch(
            repo=args.repo,
            pr_number=args.pr_number,
            diff_out=args.diff_out,
            changed_files_out=args.changed_files_out,
            changed_lines_out=args.changed_lines_out,
            summary_out=args.summary_out,
            comments_out=args.comments_out,
            prior_summaries_out=args.prior_summaries_out,
            review_base_files_out=args.review_base_files_out,
            pr_full_diff_out=args.pr_full_diff_out,
            pr_base_files_out=args.pr_base_files_out,
            cache_dir=cache_dir,
            cache_ttl_seconds=cache_ttl_seconds,
            diff_source=args.diff_source,
            stack_dedup=args.stack_dedup == "on",
            run_mode=args.run_mode,
            requested_by=os.environ.get(REQUESTED_BY_ENV, "").strip() or None,
        )
    except subprocess.CalledProcessError as e:
        logger.error(
            "subprocess failed: %s\nstderr: %s",
            " ".join(e.cmd),
            (e.stderr or "").strip(),
        )
        return 1
    except (json.JSONDecodeError, KeyError, OSError):
        logger.exception("Failed to parse or write PR metadata")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during PR metadata fetch")
        return 1
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
