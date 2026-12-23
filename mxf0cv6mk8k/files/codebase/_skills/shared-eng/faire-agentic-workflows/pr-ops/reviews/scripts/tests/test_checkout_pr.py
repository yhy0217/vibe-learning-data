"""Tests for checkout_pr.py."""

from __future__ import annotations

import subprocess

import checkout_pr
import pytest

_FETCH_PULL_REF_ARGV = ("git", "fetch", "--quiet", "origin", "refs/pull/519/head")
_DETACH_ARGV = ("git", "checkout", "--quiet", "--detach", "FETCH_HEAD")
_REST_HEAD_ARGV = (
    "gh",
    "api",
    "repos/Faire/shared-eng/pulls/519",
    "--jq",
    ".head.sha",
)


@pytest.fixture(autouse=True)
def sleeps(monkeypatch):
    recorded: list[float] = []
    monkeypatch.setattr(checkout_pr.time, "sleep", recorded.append)
    return recorded


def test_happy_path(fake_subprocess_run, caplog):
    responses, calls = fake_subprocess_run
    responses[_FETCH_PULL_REF_ARGV] = (0, "", "")
    responses[_DETACH_ARGV] = (0, "", "")
    responses[("git", "rev-parse", "HEAD")] = (
        0,
        "e2a30ea3b782539247b6e81a852d489d22b96d35\n",
        "",
    )
    responses[_REST_HEAD_ARGV] = (
        0,
        "e2a30ea3b782539247b6e81a852d489d22b96d35\n",
        "",
    )

    exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 0
    assert _FETCH_PULL_REF_ARGV in calls
    assert _DETACH_ARGV in calls
    # The pull-ref path must never touch GraphQL (`gh pr ...`).
    assert not any(c[:2] == ("gh", "pr") for c in calls)


def test_pull_ref_fetch_failure(fake_subprocess_run, caplog):
    responses, _ = fake_subprocess_run
    responses[_FETCH_PULL_REF_ARGV] = (
        1,
        "",
        "fatal: couldn't find remote ref refs/pull/519/head",
    )

    with caplog.at_level("ERROR"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 1
    assert any("refs/pull/519/head" in r.message for r in caplog.records)


def test_rest_verification_failure(fake_subprocess_run, caplog, sleeps):
    """A REST head-SHA lookup that fails on every retry must fail the op
    (verification is mandatory), surfacing gh's stderr."""
    responses, calls = fake_subprocess_run
    responses[_FETCH_PULL_REF_ARGV] = (0, "", "")
    responses[_DETACH_ARGV] = (0, "", "")
    responses[_REST_HEAD_ARGV] = (
        1,
        "",
        "gh: API rate limit exceeded",
    )

    with caplog.at_level("ERROR"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 1
    assert any("rate limit" in r.message for r in caplog.records)
    assert (
        calls.count(_REST_HEAD_ARGV) == len(checkout_pr.REST_RETRY_DELAYS_SECONDS) + 1
    )
    assert sleeps == list(checkout_pr.REST_RETRY_DELAYS_SECONDS)


def test_rest_verification_recovers_after_transient_failure(
    fake_subprocess_run, monkeypatch, caplog, sleeps
):
    """A non-JSON body (e.g. a proxy error page) on the first REST call is
    retried instead of skipping the whole review."""
    responses, _ = fake_subprocess_run
    responses[_FETCH_PULL_REF_ARGV] = (0, "", "")
    responses[_DETACH_ARGV] = (0, "", "")
    responses[_REST_HEAD_ARGV] = (0, "", "")
    monkeypatch.setattr(checkout_pr, "_current_head_sha", lambda: _HEAD_SHA)
    results = iter(
        [
            subprocess.CalledProcessError(
                1,
                list(_REST_HEAD_ARGV),
                "",
                "invalid character 'U' looking for beginning of value",
            ),
            subprocess.CompletedProcess(list(_REST_HEAD_ARGV), 0, _HEAD_SHA + "\n", ""),
        ]
    )
    real_run = checkout_pr._run

    def _flaky_run(argv):
        if tuple(argv) != _REST_HEAD_ARGV:
            return real_run(argv)
        result = next(results)
        if isinstance(result, Exception):
            raise result
        return result

    monkeypatch.setattr(checkout_pr, "_run", _flaky_run)

    with caplog.at_level("WARNING"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 0
    assert sleeps == [checkout_pr.REST_RETRY_DELAYS_SECONDS[0]]
    assert any("retrying" in r.getMessage() for r in caplog.records)


_STALE_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
_HEAD_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
_FETCH_HEAD_SHA_ARGV = ("git", "fetch", "--quiet", "origin", _HEAD_SHA)
_DETACH_HEAD_SHA_ARGV = ("git", "checkout", "--quiet", "--detach", _HEAD_SHA)


def _stale_pull_ref(responses, monkeypatch, head_shas):
    """Pull ref lands on `_STALE_SHA` while REST reports `_HEAD_SHA`;
    `head_shas` are the successive `git rev-parse HEAD` results."""
    responses[_FETCH_PULL_REF_ARGV] = (0, "", "")
    responses[_DETACH_ARGV] = (0, "", "")
    responses[_REST_HEAD_ARGV] = (0, _HEAD_SHA + "\n", "")
    shas = iter(head_shas)
    monkeypatch.setattr(checkout_pr, "_current_head_sha", lambda: next(shas))


def test_stale_pull_ref_falls_back_to_head_sha(
    fake_subprocess_run, monkeypatch, caplog
):
    """When the pull ref is not at the PR's REST head SHA (GitHub left it on
    the pre-force-push commit, or a push raced the fetch), the op fetches
    and checks out the head SHA directly instead of failing the review."""
    responses, calls = fake_subprocess_run
    _stale_pull_ref(responses, monkeypatch, [_STALE_SHA, _HEAD_SHA])
    responses[_FETCH_HEAD_SHA_ARGV] = (0, "", "")
    responses[_DETACH_HEAD_SHA_ARGV] = (0, "", "")

    with caplog.at_level("WARNING"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 0
    assert calls[-2:] == [_FETCH_HEAD_SHA_ARGV, _DETACH_HEAD_SHA_ARGV]
    assert not any(c[:2] == ("gh", "pr") for c in calls)
    msgs = " ".join(r.getMessage() for r in caplog.records)
    assert _STALE_SHA in msgs
    assert _HEAD_SHA in msgs


def test_stale_pull_ref_head_sha_fetch_failure(
    fake_subprocess_run, monkeypatch, caplog
):
    """A head SHA that cannot be fetched must still fail the op."""
    responses, _ = fake_subprocess_run
    _stale_pull_ref(responses, monkeypatch, [_STALE_SHA])
    responses[_FETCH_HEAD_SHA_ARGV] = (
        128,
        "",
        f"fatal: remote error: upload-pack: not our ref {_HEAD_SHA}",
    )

    with caplog.at_level("ERROR"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 1
    assert any("not our ref" in r.message for r in caplog.records)


def test_head_sha_mismatch_after_fallback(fake_subprocess_run, monkeypatch, caplog):
    """Verification stays mandatory: if HEAD is still not the PR's head SHA
    after the direct fetch, the op fails."""
    responses, _ = fake_subprocess_run
    _stale_pull_ref(responses, monkeypatch, [_STALE_SHA, _STALE_SHA])
    responses[_FETCH_HEAD_SHA_ARGV] = (0, "", "")
    responses[_DETACH_HEAD_SHA_ARGV] = (0, "", "")

    with caplog.at_level("ERROR"):
        exit_code = checkout_pr.main(["--repo", "shared-eng", "--pr-number", "519"])

    assert exit_code == 1
    msgs = " ".join(r.message for r in caplog.records if r.levelname == "ERROR")
    assert _STALE_SHA in msgs
    assert _HEAD_SHA in msgs


def test_merge_sha_path_skips_pull_ref_and_rest(fake_subprocess_run, caplog):
    """With --merge-sha, the op fetches and detaches that SHA directly and
    makes no gh API calls at all."""
    responses, calls = fake_subprocess_run
    sha = "dddddddddddddddddddddddddddddddddddddddd"
    responses[("git", "fetch", "--quiet", "origin", sha)] = (0, "", "")
    responses[("git", "checkout", "--quiet", "--detach", sha)] = (0, "", "")
    responses[("git", "rev-parse", "HEAD")] = (0, sha + "\n", "")

    exit_code = checkout_pr.main(
        ["--repo", "shared-eng", "--pr-number", "519", "--merge-sha", sha]
    )

    assert exit_code == 0
    assert not any(c[0] == "gh" for c in calls)
