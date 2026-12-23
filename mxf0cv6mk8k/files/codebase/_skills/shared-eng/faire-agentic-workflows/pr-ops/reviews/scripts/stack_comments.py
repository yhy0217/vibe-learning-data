"""stack_comments.py — Faire Review findings already posted elsewhere in a PR stack.

`apply_dedup_filter` suppresses a current-run finding that repeats an existing
comment. On its own PR that works, but a stacked PR (one whose base branch is
another PR's head) has no view of what Faire Review already said on the PRs
below it, so it can post the same concern again. The worst case is a parent
that squash-merges while the child is not yet restacked: GitHub retargets the
child to trunk, the child's diff then holds the parent's original commits, and
Faire Review reposts every parent finding on the child.

`fetch_stack_dedup_pool` walks the stack downward from the reviewed PR and
collects the trusted Faire Review inline findings on each ancestor. An
ancestor is:

- an OPEN PR whose head branch is the base branch of a PR already in the
  walk (the normal open stack), or
- a MERGED PR whose head branch was an earlier base of a PR already in the
  walk (a `BaseRefChangedEvent` — GitHub's automatic retarget after the
  parent merged and its branch was deleted), kept only while that merged
  PR's head commit is still one of the reviewed PR's own commits. That is
  the unrestacked case where the parent's code is back in this diff. Once
  the child is restacked the parent's commits drop out, and so does the
  parent's pool.

Descendants (PRs stacked on top of this one) are deliberately left out.
Suppressing a finding against an existing comment is only safe when that
comment holds a merge to the concern (see `gate_eligible_comments`). An
ancestor's comment blocks the ancestor, which has to land first, so the code
it flags cannot merge without it; a merged ancestor's code already landed and
is in this diff only until restack. A descendant's comment blocks only the
descendant: this PR can still be approved and merged with the defect, so
suppressing this PR's finding against it would drop the concern.

Only root inline comments by the Faire Review App that carry a finding-id
trailer and pass the HMAC check (`comment_signature.is_trusted_body`) are kept.
Human comments, thread replies, and summaries on other PRs never suppress a
finding here: they are not findings, and a tampered body must not help this PR
get approved (CREV-223).

Every lookup is best effort. Any failure is logged and yields whatever was
collected so far, so stack discovery can never fail a review.
"""

from __future__ import annotations

import json
import logging
import re
import subprocess  # nosec B404
import urllib.parse
from typing import Any, Callable

from comment_signature import is_trusted_body
from gate_eligible_comments import is_faire_review_login

logger = logging.getLogger(__name__)

# Upper bound on ancestors collected. Real stacks are a handful deep; the cap
# bounds the API calls one review can spend when something unusual (a cycle
# of retargets, a very tall stack) shows up.
MAX_STACK_ANCESTORS = 10

# `[//]: # (faire-review-finding-id: <uuid>)` is appended by
# post_github_comments.py to every inline finding; the legacy HTML-comment
# form is also accepted. Matching it keeps acceptance-verdict replies and other
# non-finding bot comments out of the pool.
_FINDING_ID_RE = re.compile(
    r"\[//\]:\s*#\s*\(\s*faire-review-finding-id:\s*[0-9a-fA-F-]{36}\s*\)"
    r"|<!--\s*faire-finding-id:\s*[0-9a-fA-F-]{36}\s*-->"
)

# One cheap GraphQL call per PR in the walk (~1 point): the base branch, the
# open PR whose head is that base (`Ref.associatedPullRequests` is keyed on the
# head ref), and the PR's earlier bases.
STACK_LINKS_QUERY = """
query($owner: String!, $name: String!, $number: Int!) {
  repository(owner: $owner, name: $name) {
    pullRequest(number: $number) {
      baseRefName
      baseRef {
        associatedPullRequests(states: [OPEN], first: 5) {
          nodes { number url headRefName headRefOid isCrossRepository }
        }
      }
      timelineItems(itemTypes: [BASE_REF_CHANGED_EVENT], last: 10) {
        nodes { ... on BaseRefChangedEvent { previousRefName } }
      }
    }
  }
}
"""

Runner = Callable[[list[str]], str]


def _run_gh(argv: list[str]) -> str:
    return subprocess.run(  # nosec B603
        argv,
        check=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        capture_output=True,
    ).stdout


def empty_pool() -> dict[str, Any]:
    """The `stack_dedup_pool` shape with nothing in it."""
    return {"source_prs": [], "review_comments": []}


def _stack_links(repo: str, number: int, run: Runner) -> dict[str, Any]:
    out = run(
        [
            "gh",
            "api",
            "graphql",
            "-F",
            "owner=Faire",
            "-F",
            f"name={repo}",
            "-F",
            f"number={number}",
            "-f",
            f"query={STACK_LINKS_QUERY}",
        ]
    )
    pr = json.loads(out)["data"]["repository"]["pullRequest"] or {}
    base_ref = pr.get("baseRefName")
    open_parents = [
        node
        for node in ((pr.get("baseRef") or {}).get("associatedPullRequests") or {}).get(
            "nodes"
        )
        or []
        if isinstance(node, dict)
        and not node.get("isCrossRepository")
        and isinstance(node.get("number"), int)
    ]
    previous_bases: list[str] = []
    for node in (pr.get("timelineItems") or {}).get("nodes") or []:
        ref = (node or {}).get("previousRefName")
        if (
            isinstance(ref, str)
            and ref
            and ref != base_ref
            and ref not in previous_bases
        ):
            previous_bases.append(ref)
    return {"open_parents": open_parents, "previous_bases": previous_bases}


def _merged_prs_with_head(repo: str, ref: str, run: Runner) -> list[dict[str, Any]]:
    head = urllib.parse.quote(f"Faire:{ref}", safe=":")
    out = run(
        [
            "gh",
            "api",
            f"repos/Faire/{repo}/pulls?head={head}&state=closed&per_page=10",
        ]
    )
    pulls = json.loads(out or "[]")
    return [
        p
        for p in pulls
        if isinstance(p, dict)
        and p.get("merged_at")
        and isinstance(p.get("number"), int)
    ]


def _review_comments(repo: str, number: int, run: Runner) -> list[dict[str, Any]]:
    out = run(
        [
            "gh",
            "api",
            "--paginate",
            f"repos/Faire/{repo}/pulls/{number}/comments",
            "-q",
            ".[]",
        ]
    )
    return [json.loads(line) for line in out.splitlines() if line.strip()]


def is_stack_finding(comment: dict[str, Any]) -> bool:
    """True for a trusted root Faire Review inline finding (REST shape)."""
    if not is_faire_review_login((comment.get("user") or {}).get("login")):
        return False
    if comment.get("in_reply_to_id") is not None:
        return False
    body = comment.get("body")
    if not isinstance(body, str) or not _FINDING_ID_RE.search(body):
        return False
    return is_trusted_body(body)


def _pool_comment(comment: dict[str, Any], source: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": comment.get("id"),
        "url": comment.get("html_url"),
        "path": comment.get("path"),
        "line": comment.get("line"),
        "original_line": comment.get("original_line"),
        "subject_type": comment.get("subject_type"),
        **({"side": "LEFT"} if comment.get("side") == "LEFT" else {}),
        "body": comment.get("body", ""),
        "author": (comment.get("user") or {}).get("login"),
        "source_pr": source["number"],
        "source_pr_state": source["state"],
    }


def _parents_of(
    repo: str, number: int, own_commits: set[str], run: Runner
) -> list[dict[str, Any]]:
    """The ancestors directly below `number`. Each lookup fails on its own.

    A failed links call yields no parents for this PR; a failed merged-PR
    lookup drops only that earlier base. Either way the walk keeps what it
    already found, so one bad call leaves a partial pool, not an empty one.
    """
    try:
        links = _stack_links(repo, number, run)
    except Exception:  # noqa: BLE001 — discovery must never fail the review
        logger.warning(
            "Stack lookup failed for PR #%s; not walking below it",
            number,
            exc_info=True,
        )
        return []
    parents: list[dict[str, Any]] = [
        {"number": p["number"], "url": p.get("url"), "state": "open"}
        for p in links["open_parents"]
    ]
    for ref in links["previous_bases"]:
        try:
            merged = _merged_prs_with_head(repo, ref, run)
        except Exception:  # noqa: BLE001 — skip this base, keep the rest
            logger.warning(
                "Merged-PR lookup for earlier base %r of PR #%s failed; skipping it",
                ref,
                number,
                exc_info=True,
            )
            continue
        parents.extend(
            {"number": p["number"], "url": p.get("html_url"), "state": "merged"}
            for p in merged
            # Still in this PR's history: not restacked off it yet.
            if (p.get("head") or {}).get("sha") in own_commits
        )
    return parents


def _find_ancestors(
    repo: str, pr_number: int, own_commits: set[str], run: Runner
) -> list[dict[str, Any]]:
    seen = {pr_number}
    ancestors: list[dict[str, Any]] = []
    frontier = [pr_number]
    while frontier and len(ancestors) < MAX_STACK_ANCESTORS:
        for pr in _parents_of(repo, frontier.pop(0), own_commits, run):
            if pr["number"] in seen or len(ancestors) >= MAX_STACK_ANCESTORS:
                continue
            seen.add(pr["number"])
            ancestors.append(pr)
            frontier.append(pr["number"])
    return ancestors


def fetch_stack_dedup_pool(
    repo: str,
    pr_number: int,
    own_commits: list[str],
    *,
    run: Runner = _run_gh,
) -> dict[str, Any]:
    """Collect trusted Faire Review findings from this PR's stack ancestors.

    Returns `{"source_prs": [{number, url, state}], "review_comments": [...]}`.
    `source_prs` lists only ancestors whose comments were read. Never raises.
    """
    pool = empty_pool()
    ancestors = _find_ancestors(repo, pr_number, set(own_commits), run)
    for ancestor in ancestors:
        try:
            comments = _review_comments(repo, ancestor["number"], run)
        except Exception:  # noqa: BLE001 — skip this ancestor, keep the rest
            logger.warning(
                "Could not read comments on stack ancestor #%s; skipping it",
                ancestor["number"],
                exc_info=True,
            )
            continue
        pool["source_prs"].append(ancestor)
        pool["review_comments"].extend(
            _pool_comment(c, ancestor)
            for c in comments
            if isinstance(c, dict) and is_stack_finding(c)
        )
    if ancestors:
        logger.info(
            "Cross-stack dedup: %d finding(s) from ancestor PR(s) %s",
            len(pool["review_comments"]),
            ", ".join(f"#{a['number']}" for a in pool["source_prs"]),
        )
    return pool
