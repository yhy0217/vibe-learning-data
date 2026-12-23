"""Tests for review_threads_cache.py."""

from __future__ import annotations

import json
from pathlib import Path

import review_threads_cache

_REPO = "datascience"
_PR = 519
_FETCHED_AT = "2026-07-20T12:00:00Z"
_WITHIN_TTL = "2026-07-20T12:10:00Z"  # +600s
_PAST_TTL = "2026-07-20T13:00:00Z"  # +3600s
_FRESH_THREADS = [{"id": "fresh"}]
_CACHED_THREADS = [{"id": "cached"}]


class _Recorder:
    def __init__(self, threads: list[dict], probe_result: bool = False) -> None:
        self.threads = threads
        self.probe_result = probe_result
        self.fetch_calls = 0
        self.probe_calls: list[str] = []

    def fetch(self) -> list[dict]:
        self.fetch_calls += 1
        return self.threads

    def probe(self, since: str) -> bool:
        self.probe_calls.append(since)
        return self.probe_result


def _seed_cache(cache_dir: Path, *, fetched_at: str, head_sha: str = "oldsha") -> None:
    review_threads_cache._save(
        cache_dir, _REPO, _PR, _CACHED_THREADS, head_sha, fetched_at
    )


def _resolve(
    cache_dir: Path, rec: _Recorder, now_iso: str, **kwargs
) -> review_threads_cache.ResolvedThreads:
    return review_threads_cache.resolve_review_threads(
        _REPO,
        _PR,
        kwargs.pop("head_sha", "headsha"),
        cache_dir=cache_dir,
        fetch_threads=rec.fetch,
        probe_new_comments_since=rec.probe,
        now_iso=now_iso,
        **kwargs,
    )


def test_cold_cache_fetches_and_writes(tmp_path):
    rec = _Recorder(_FRESH_THREADS)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_FETCHED_AT, head_sha="abc123")

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert rec.probe_calls == []  # nothing to probe on a cold cache
    assert outcome == {
        "outcome": "refetch",
        "reason": "no_cached_baseline",
        "age_seconds": -1,
    }
    written = json.loads(
        (tmp_path / f"review_threads_{_REPO}_pr{_PR}.json").read_text()
    )
    assert written["threads"] == _FRESH_THREADS
    assert written["head_sha"] == "abc123"
    assert written["fetched_at"] == _FETCHED_AT


def test_reuses_within_ttl_when_probe_clean(tmp_path):
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS, probe_result=False)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL)

    assert threads == _CACHED_THREADS  # reused, not the fresh fetch
    assert rec.fetch_calls == 0
    assert rec.probe_calls == [_FETCHED_AT]
    assert outcome == {"outcome": "reuse", "reason": "", "age_seconds": 600}


def test_reuse_does_not_rewrite_baseline_timestamp(tmp_path):
    """Reuse must not refresh fetched_at, or the TTL would never expire."""
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS, probe_result=False)

    _resolve(tmp_path, rec, now_iso=_WITHIN_TTL)

    written = json.loads(
        (tmp_path / f"review_threads_{_REPO}_pr{_PR}.json").read_text()
    )
    assert written["fetched_at"] == _FETCHED_AT
    assert written["threads"] == _CACHED_THREADS


def test_new_commit_alone_still_reuses(tmp_path):
    """A different head SHA (no new comments, within TTL) reuses the baseline —
    accepting slightly stale `outdated`; this is the cross-commit saving."""
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT, head_sha="oldsha")
    rec = _Recorder(_FRESH_THREADS, probe_result=False)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL, head_sha="newsha")

    assert threads == _CACHED_THREADS
    assert rec.fetch_calls == 0
    assert outcome["outcome"] == "reuse"


def test_new_comment_forces_refetch(tmp_path):
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS, probe_result=True)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL)

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    written = json.loads(
        (tmp_path / f"review_threads_{_REPO}_pr{_PR}.json").read_text()
    )
    assert written["threads"] == _FRESH_THREADS
    assert written["fetched_at"] == _WITHIN_TTL  # refreshed on refetch
    assert outcome == {
        "outcome": "refetch",
        "reason": "new_inline_comment",
        "age_seconds": 600,
    }


def test_ttl_expiry_forces_refetch_without_probing(tmp_path):
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS, probe_result=False)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_PAST_TTL)

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert rec.probe_calls == []  # TTL check short-circuits before the probe
    assert outcome == {
        "outcome": "refetch",
        "reason": "ttl_expired",
        "age_seconds": 3600,
    }


def test_probe_failure_refetches(tmp_path):
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS)

    def _boom(_since: str) -> bool:
        raise RuntimeError("gh exploded")

    threads, outcome = review_threads_cache.resolve_review_threads(
        _REPO,
        _PR,
        "headsha",
        cache_dir=tmp_path,
        fetch_threads=rec.fetch,
        probe_new_comments_since=_boom,
        now_iso=_WITHIN_TTL,
    )

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert outcome["reason"] == "probe_failed"


def test_corrupt_cache_refetches(tmp_path):
    (tmp_path / f"review_threads_{_REPO}_pr{_PR}.json").write_text("{not json")
    rec = _Recorder(_FRESH_THREADS)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL)

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert outcome["reason"] == "no_cached_baseline"


def test_version_mismatch_refetches(tmp_path):
    (tmp_path / f"review_threads_{_REPO}_pr{_PR}.json").write_text(
        json.dumps({"version": 999, "fetched_at": _FETCHED_AT, "threads": []})
    )
    rec = _Recorder(_FRESH_THREADS)

    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL)

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert outcome["reason"] == "no_cached_baseline"


def test_custom_ttl_respected(tmp_path):
    _seed_cache(tmp_path, fetched_at=_FETCHED_AT)
    rec = _Recorder(_FRESH_THREADS, probe_result=False)

    # 600s elapsed; a 300s ttl is exceeded -> refetch.
    threads, outcome = _resolve(tmp_path, rec, now_iso=_WITHIN_TTL, ttl_seconds=300)

    assert threads == _FRESH_THREADS
    assert rec.fetch_calls == 1
    assert outcome["reason"] == "ttl_expired"
