"""review_threads_cache.py — reuse-vs-refetch policy for the PR review-thread pager.

The inline review-thread pager (paginated GraphQL) is the dominant consumer of
the shared gh-app-faire-review GraphQL rate-limit bucket: it re-pages every
historical thread on every build, and faire-review runs several builds per PR.
This lets a build reuse the threads a previous build wrote to
FAIRE_REVIEW_CACHE_DIR (restored by the Buildkite cache plugin) instead of
paging GraphQL again, refetching only when something actually changed.

`resolve_review_threads` decides reuse vs refetch:
  * No cached baseline -> full fetch (cold cache).
  * Cache older than the TTL -> full fetch (bounds the two staleness signals a
    cheap probe cannot see; see below).
  * A cheap REST probe finds an inline review comment created/edited since the
    cache was written -> full fetch (covers new comments, replies, new threads).
  * Otherwise -> reuse the cached threads verbatim.

It returns the threads alongside a `CacheOutcome` recording which branch it
took, so callers can surface the decision somewhere observable rather than
only in a log line.

A new head commit alone does NOT force a refetch. GitHub recomputes each
comment's `outdated` flag against the current head, so reused threads can carry
slightly stale `outdated`/resolution state after a push that added no comments.
That is intentional and safe: outdated/resolved threads only feed dedup — never
the unresolved-approval gate (see gate_eligible_comments) — and every staleness
case here errs toward keeping a thread in scope (over-blocking), never toward
dropping a live blocker. The TTL periodically forces a full refresh so any drift
the probe cannot observe (notably a thread resolved/unresolved with no new
comment) cannot persist.

Reuse never rewrites the baseline, so `fetched_at` keeps counting down toward
the TTL rather than being refreshed on every reuse. Correctness is independent
of the cache: resolved threads flow through the same _build_comments pipeline as
a cold fetch, and when FAIRE_REVIEW_CACHE_DIR is unset the caller skips this
module entirely.
"""

from __future__ import annotations

import datetime
import json
import logging
from collections.abc import Callable
from pathlib import Path
from typing import Any, NamedTuple, TypedDict

logger = logging.getLogger(__name__)

DEFAULT_TTL_SECONDS = 1800

OUTCOME_REUSE = "reuse"
OUTCOME_REFETCH = "refetch"
# Caching is off (FAIRE_REVIEW_CACHE_DIR unset) — set by the caller, never here.
OUTCOME_DISABLED = "disabled"

REASON_NO_BASELINE = "no_cached_baseline"
REASON_UNREADABLE_TIMESTAMP = "unreadable_timestamp"
REASON_TTL_EXPIRED = "ttl_expired"
REASON_NEW_INLINE_COMMENT = "new_inline_comment"
REASON_PROBE_FAILED = "probe_failed"

_CACHE_VERSION = 1
_ISO_FMT = "%Y-%m-%dT%H:%M:%SZ"


class CacheOutcome(TypedDict):
    """Machine-readable record of the reuse-vs-refetch decision.

    Surfaced on the orchestrator op's stdout so the decision is observable in
    the Buildkite job log. The module's `logger.info` lines go to stderr, which
    the agent runner does not echo, so logs alone cannot answer "how often does
    this cache actually help, and which reason dominates".

    `age_seconds` is the age of the baseline the decision was made against, or
    -1 when there was no baseline or its timestamp was unreadable.
    """

    outcome: str
    reason: str
    age_seconds: int


class ResolvedThreads(NamedTuple):
    threads: list[dict[str, Any]]
    outcome: CacheOutcome


class _Decision(NamedTuple):
    """`reason` is None when the cached threads are safe to reuse."""

    reason: str | None
    detail: str
    age_seconds: float | None


def _cache_path(cache_dir: Path, repo: str, pr_number: int) -> Path:
    return cache_dir / f"review_threads_{repo}_pr{pr_number}.json"


def _parse_iso(value: Any) -> datetime.datetime | None:
    if not isinstance(value, str) or not value:
        return None
    try:
        return datetime.datetime.strptime(value, _ISO_FMT).replace(tzinfo=datetime.UTC)
    except ValueError:
        return None


def _age_seconds(fetched_at: Any, now_iso: str) -> float | None:
    then = _parse_iso(fetched_at)
    now = _parse_iso(now_iso)
    if then is None or now is None:
        return None
    return (now - then).total_seconds()


def _load(cache_dir: Path, repo: str, pr_number: int) -> dict[str, Any] | None:
    """Return the cached `{version, head_sha, fetched_at, threads}`, or None.

    Any unreadable / malformed / version-mismatched baseline returns None so
    the caller falls back to a full fetch — a corrupt cache never blocks a
    review.
    """
    path = _cache_path(cache_dir, repo, pr_number)
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        logger.warning("faire-review cache: unreadable baseline at %s", path)
        return None
    if not isinstance(data, dict) or data.get("version") != _CACHE_VERSION:
        return None
    if not isinstance(data.get("threads"), list):
        return None
    return data


def _save(
    cache_dir: Path,
    repo: str,
    pr_number: int,
    threads: list[dict[str, Any]],
    head_sha: str,
    fetched_at: str,
) -> None:
    path = _cache_path(cache_dir, repo, pr_number)
    try:
        cache_dir.mkdir(parents=True, exist_ok=True)
        path.write_text(
            json.dumps(
                {
                    "version": _CACHE_VERSION,
                    "head_sha": head_sha,
                    "fetched_at": fetched_at,
                    "threads": threads,
                }
            ),
            encoding="utf-8",
        )
    except OSError:
        logger.warning("faire-review cache: could not write baseline at %s", path)


def _decide(
    cached: dict[str, Any] | None,
    now_iso: str,
    ttl_seconds: int,
    probe_new_comments_since: Callable[[str], bool],
) -> _Decision:
    """Decide whether the cached threads can be reused, and why not if they can't."""
    if cached is None:
        return _Decision(REASON_NO_BASELINE, "no cached baseline", None)
    fetched_at = cached.get("fetched_at")
    age = _age_seconds(fetched_at, now_iso)
    if age is None:
        return _Decision(
            REASON_UNREADABLE_TIMESTAMP, "cache timestamp unreadable", None
        )
    if age >= ttl_seconds:
        return _Decision(
            REASON_TTL_EXPIRED, f"cache age {int(age)}s >= ttl {ttl_seconds}s", age
        )
    try:
        if probe_new_comments_since(fetched_at):
            return _Decision(
                REASON_NEW_INLINE_COMMENT, "new inline review comment since cache", age
            )
    except Exception:
        # A failed probe must never block the review; fall back to a full fetch.
        logger.warning("faire-review cache: probe failed; refetching", exc_info=True)
        return _Decision(REASON_PROBE_FAILED, "probe failed", age)
    return _Decision(None, "", age)


def resolve_review_threads(
    repo: str,
    pr_number: int,
    head_sha: str,
    *,
    cache_dir: Path,
    fetch_threads: Callable[[], list[dict[str, Any]]],
    probe_new_comments_since: Callable[[str], bool],
    now_iso: str,
    ttl_seconds: int = DEFAULT_TTL_SECONDS,
) -> ResolvedThreads:
    """Reuse the cached review threads when safe, else fetch and re-cache them."""
    cached = _load(cache_dir, repo, pr_number)
    decision = _decide(cached, now_iso, ttl_seconds, probe_new_comments_since)
    age = -1 if decision.age_seconds is None else int(decision.age_seconds)
    if decision.reason is None and cached is not None:
        threads: list[dict[str, Any]] = cached["threads"]
        logger.info(
            "faire-review cache: reusing %d cached review thread(s)", len(threads)
        )
        return ResolvedThreads(
            threads,
            CacheOutcome(outcome=OUTCOME_REUSE, reason="", age_seconds=age),
        )
    logger.info("faire-review cache: fetching review threads (%s)", decision.detail)
    threads = fetch_threads()
    _save(cache_dir, repo, pr_number, threads, head_sha, now_iso)
    return ResolvedThreads(
        threads,
        CacheOutcome(outcome=OUTCOME_REFETCH, reason=decision.reason, age_seconds=age),
    )
