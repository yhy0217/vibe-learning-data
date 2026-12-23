#!/usr/bin/env python3
"""
checkout_pr.py — Check out a GitHub PR via its `refs/pull/<n>/head` ref.

Fetches `refs/pull/<pr_number>/head` from origin and detach-checks-out
`FETCH_HEAD`, then verifies the checkout by comparing the current HEAD
commit SHA to the PR's head SHA from the REST API. When the two differ, it
fetches and detach-checks-out the REST head SHA directly. Scripts run as
subprocesses and cannot mutate the parent process's cwd; callers are
responsible for running this script from inside the target repo's git
working tree.

The pull ref (git protocol) + REST verification is deliberate: this op is
the root of the review DAG, and its previous `gh pr checkout` +
`gh pr view --json headRefOid` implementation spent the shared
gh-app-faire-review installation's GraphQL budget — the bucket the
review-threads pager exhausts — so a dry bucket failed every build at
checkout before any cheaper op could run. The pull-ref fetch consumes no
API quota at all (GitHub advertises `refs/pull/<n>/head` for every PR,
fork PRs included), and the verification call draws from the separate
REST bucket. Detached HEAD is fine downstream: the merge-sha path below
already detaches, and metadata staging only needs git plumbing plus the
working tree. The commit SHA (never a branch name) is authoritative.

The pull ref can lag the PR: GitHub has left `refs/pull/<n>/head` on the
pre-force-push commit for over half an hour while REST and the branch ref
already reported the new head, so every build in that window failed at
checkout and posted no review. A push can also land between the fetch and
the REST call. Both cases resolve the same way — the REST head SHA is the
commit to review, and fetching it by SHA is still plain git protocol.

The REST call is retried after each delay in `REST_RETRY_DELAYS_SECONDS`.
As the DAG's root op, one transient failure here (an egress-proxy or
upstream error page that `gh --jq` cannot parse) otherwise skips the whole
review.

Usage:
    python3 checkout_pr.py --repo <repo> --pr-number <n>

Arguments:
    --repo        Repository name under the Faire org (e.g. backend, frontend).
    --pr-number   Pull request number.

Exit codes:
    0 — Success.
    1 — `gh` or `git` subprocess failed, current HEAD does not match the
        PR's head commit even after the direct head-SHA fetch, or invalid
        arguments.
"""

from __future__ import annotations

import argparse
import logging
import subprocess  # nosec B404
import sys
import time

logger = logging.getLogger(__name__)

REST_RETRY_DELAYS_SECONDS = (2, 5)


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


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(argv: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(  # nosec B603
        argv, check=True, text=True, capture_output=True
    )


def _current_head_sha() -> str:
    return _run(["git", "rev-parse", "HEAD"]).stdout.strip()


def _rest_pr_head_sha(repo: str, pr_number: int) -> str:
    """The PR's head SHA via REST (`pulls/{n}`), not GraphQL (`gh pr view`).

    REST draws from a separate installation rate-limit bucket than the
    GraphQL one the review-threads pager pressures (see module docstring).
    Retried after each delay in `REST_RETRY_DELAYS_SECONDS`.
    """
    argv = ["gh", "api", f"repos/Faire/{repo}/pulls/{pr_number}", "--jq", ".head.sha"]
    for delay in (*REST_RETRY_DELAYS_SECONDS, None):
        try:
            return _run(argv).stdout.strip()
        except subprocess.CalledProcessError as err:
            if delay is None:
                raise
            logger.warning(
                "PR #%s head SHA lookup failed (%s); retrying in %ss",
                pr_number,
                (err.stderr or "").strip(),
                delay,
            )
        time.sleep(delay)
    raise AssertionError("unreachable")


def _checkout_sha(sha: str, label: str) -> None:
    """Fetch a commit by SHA and detach-checkout it.

    Used for merged PRs whose source branch has been deleted on origin
    (Faire's default policy after merge), where `gh pr checkout` would
    fail with `couldn't find remote ref refs/heads/<head_ref>`; the
    merge commit always remains reachable on `main`. Also used for a
    live PR whose pull ref disagrees with its REST head SHA, which is
    reachable from the PR's branch. Either way a targeted fetch works
    via `uploadpack.allowReachableSHA1InWant`.

    `label` names the SHA's role in the error message.
    """
    _run(["git", "fetch", "--quiet", "origin", sha])
    _run(["git", "checkout", "--quiet", "--detach", sha])
    actual = _current_head_sha()
    if actual != sha:
        raise RuntimeError(
            f"`git checkout --detach {sha}` reported success but current "
            f"HEAD is {actual!r}, expected {sha!r} ({label})"
        )


def checkout(repo: str, pr_number: int, merge_sha: str = "") -> None:
    """Check out the PR. Prefers merge_sha (works for merged PRs with deleted
    source branches); otherwise fetches the PR's `refs/pull/<n>/head` ref
    (live, unmerged PR runs) and, when that ref is not at the PR's REST
    head SHA, the head SHA itself.
    """
    if merge_sha:
        _checkout_sha(merge_sha, "merge SHA")
        return

    _run(["git", "fetch", "--quiet", "origin", f"refs/pull/{pr_number}/head"])
    _run(["git", "checkout", "--quiet", "--detach", "FETCH_HEAD"])

    expected = _rest_pr_head_sha(repo, pr_number)
    actual = _current_head_sha()
    if actual == expected:
        return
    logger.warning(
        "refs/pull/%s/head is at %s but PR #%s head SHA is %s; "
        "fetching the head SHA directly",
        pr_number,
        actual,
        pr_number,
        expected,
    )
    _checkout_sha(expected, f"PR #{pr_number} head SHA")


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, help="Repo name under Faire org")
    parser.add_argument(
        "--pr-number", required=True, type=_pr_number_arg, help="PR number"
    )
    parser.add_argument(
        "--merge-sha",
        default="",
        help=(
            "Optional merge commit SHA. When set, the script fetches and "
            "detach-checks-out this SHA directly instead of running "
            "`gh pr checkout` — required for merged PRs whose source branch "
            "has been deleted on origin (Faire's default after merge)."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)
    try:
        checkout(args.repo, args.pr_number, args.merge_sha)
    except subprocess.CalledProcessError as e:
        logger.error(
            "subprocess failed: %s\nstderr: %s",
            " ".join(e.cmd),
            (e.stderr or "").strip(),
        )
        return 1
    except RuntimeError as e:
        logger.error("%s", e)
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during PR checkout")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
