"""Test helpers for pr-ops review scripts."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

import pytest

SCRIPT_DIR = Path(__file__).resolve().parents[1]

if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

FakeResponses = dict[tuple[str, ...], tuple[int, str, str]]


@pytest.fixture(autouse=True)
def _clear_comment_hmac_secret(monkeypatch: pytest.MonkeyPatch) -> None:
    """Unsigned-legacy default: ambient HMAC secret must not perturb tests.

    Tests that exercise CREV-223 set ``FAIRE_REVIEW_COMMENT_HMAC_SECRET``
    explicitly. Production posts sign only when that env var is present.
    """
    monkeypatch.delenv("FAIRE_REVIEW_COMMENT_HMAC_SECRET", raising=False)


@pytest.fixture(autouse=True)
def _no_published_skill_health(monkeypatch: pytest.MonkeyPatch) -> None:
    """Keep the published skill health off the network and out of rendered badges.

    `test_skill_health.py` keeps the real fetch from import time to test it.
    """
    import skill_health

    monkeypatch.setattr(skill_health, "fetch_skill_health", lambda *_a, **_k: {})


@pytest.fixture(autouse=True)
def _no_pr_bot_badge_probe(monkeypatch: pytest.MonkeyPatch) -> None:
    """Fail the pr-bot badge probe without a network call, so badges use shields.

    Tests of the pr-bot badges replace `finding_types._probe_opener` themselves.
    """
    import urllib.error

    import finding_types

    class _Offline:
        def open(self, request: object, timeout: float) -> object:
            raise urllib.error.URLError("network disabled in tests")

    monkeypatch.setattr(finding_types, "_probe_opener", _Offline)
    monkeypatch.delenv("PR_BOT_API_BASE_URL", raising=False)


@pytest.fixture
def fake_subprocess_run(
    monkeypatch: pytest.MonkeyPatch,
) -> tuple[FakeResponses, list[tuple[str, ...]]]:
    """Install a fake `subprocess.run` that looks up argv in a response dict.

    Returns (responses, calls):
      - `responses` — mutable dict; tests add entries like
        `responses[("gh", "pr", "checkout", "519")] = (0, "stdout", "stderr")`.
        Keys must match the full argv tuple.
      - `calls` — list of every argv tuple the SUT invoked. Tests can assert on it.

    Unknown argv raises `AssertionError` (fail-fast on accidental calls).
    `check=True` with a non-zero returncode raises `CalledProcessError`.
    """
    # Default to caching disabled so ambient env never perturbs a test that did
    # not opt into the review-threads cache path. Cache tests set the dir back.
    monkeypatch.delenv("FAIRE_REVIEW_CACHE_DIR", raising=False)
    monkeypatch.delenv("FAIRE_REVIEW_CACHE_TTL_SECONDS", raising=False)
    monkeypatch.delenv("FAIRE_REVIEW_COMMENT_HMAC_SECRET", raising=False)

    responses: FakeResponses = {}
    calls: list[tuple[str, ...]] = []

    def _fake(
        argv: list[str], *args: object, **kwargs: object
    ) -> subprocess.CompletedProcess[str]:
        key = tuple(argv)
        calls.append(key)
        if key not in responses:
            raise AssertionError(f"Unexpected subprocess call: {argv}")
        returncode, stdout, stderr = responses[key]
        if kwargs.get("check") and returncode != 0:
            raise subprocess.CalledProcessError(returncode, argv, stdout, stderr)
        return subprocess.CompletedProcess(argv, returncode, stdout, stderr)

    monkeypatch.setattr(subprocess, "run", _fake)
    return responses, calls
