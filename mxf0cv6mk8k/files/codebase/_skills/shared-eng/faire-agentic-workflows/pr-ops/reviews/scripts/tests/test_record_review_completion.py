"""Tests for record_review_completion.py (CREV-477)."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import pytest
import record_review_completion


class _FakeResponse:
    def __init__(self, status: int = 200, url: str | None = None) -> None:
        self.status = status
        self.url = url

    def __enter__(self) -> "_FakeResponse":
        return self

    def __exit__(self, *_args: object) -> None:
        return None


def _install_urlopen(
    monkeypatch: pytest.MonkeyPatch,
    *,
    response: _FakeResponse | urllib.error.HTTPError | None = None,
) -> list[urllib.request.Request]:
    requests: list[urllib.request.Request] = []

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> _FakeResponse:
        assert timeout == record_review_completion.HTTP_TIMEOUT_SECONDS
        requests.append(request)
        if isinstance(response, urllib.error.HTTPError):
            raise response
        resolved = response or _FakeResponse()
        if resolved.url is None:
            resolved.url = request.full_url
        return resolved

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    return requests


def _pr_summary(tmp_path: Path, head_sha: str = "a" * 40) -> Path:
    path = tmp_path / "pr_summary.json"
    path.write_text(json.dumps({"head_sha": head_sha}), encoding="utf-8")
    return path


def _run(argv: list[str]) -> tuple[int, dict[str, Any]]:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = record_review_completion.main(argv)
    out = stdout.getvalue()
    return code, json.loads(out) if out.strip() else {}


def _argv(tmp_path: Path, run_mode: str) -> list[str]:
    return [
        "--repo",
        "frontend",
        "--pr-number",
        "42",
        "--pr-summary",
        str(_pr_summary(tmp_path)),
        "--run-mode",
        run_mode,
    ]


@pytest.fixture(autouse=True)
def _env(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("PR_BOT_API_KEY", "test-key")
    monkeypatch.setenv("GITHUB_BOT_API_BASE_URL", "https://github-bot.example/")


@pytest.mark.parametrize("run_mode", ["swarm", "production"])
def test_posts_completion_for_posting_modes(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, run_mode: str
) -> None:
    requests = _install_urlopen(monkeypatch)

    code, summary = _run(_argv(tmp_path, run_mode))

    assert code == 0
    assert summary == {"run_mode": run_mode, "recorded": True}
    assert len(requests) == 1
    request = requests[0]
    assert (
        request.full_url
        == "https://github-bot.example/external/faire-review/run-completed"
    )
    assert request.get_header("Authorization") == "Bearer test-key"
    assert json.loads(request.data) == {
        "repo": "frontend",
        "pull_number": 42,
        "head_sha": "a" * 40,
        "mode": run_mode,
    }


@pytest.mark.parametrize("run_mode", ["shadow", "local"])
def test_skips_non_posting_modes(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, run_mode: str
) -> None:
    requests = _install_urlopen(monkeypatch)

    code, summary = _run(_argv(tmp_path, run_mode))

    assert code == 0
    assert summary == {"run_mode": run_mode, "recorded": False}
    assert requests == []


def test_non_2xx_exits_1(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _install_urlopen(
        monkeypatch,
        response=urllib.error.HTTPError(
            url="https://github-bot.example/external/faire-review/run-completed",
            code=503,
            msg="Service Unavailable",
            hdrs=None,  # type: ignore[arg-type]
            fp=io.BytesIO(b""),
        ),
    )

    code, summary = _run(_argv(tmp_path, "swarm"))

    assert code == 1
    assert summary == {}


def test_sso_redirect_exits_1(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _install_urlopen(
        monkeypatch,
        response=_FakeResponse(url="https://faire.okta.com/oauth2/v1/authorize"),
    )

    code, summary = _run(_argv(tmp_path, "swarm"))

    assert code == 1
    assert summary == {}


def test_defaults_to_github_bot(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.delenv("GITHUB_BOT_API_BASE_URL")
    requests = _install_urlopen(monkeypatch)

    code, _ = _run(_argv(tmp_path, "swarm"))

    assert code == 0
    assert (
        requests[0].full_url
        == "https://github-bot.faire.team/external/faire-review/run-completed"
    )


def test_missing_api_key_exits_1(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.delenv("PR_BOT_API_KEY")
    requests = _install_urlopen(monkeypatch)

    code, _ = _run(_argv(tmp_path, "swarm"))

    assert code == 1
    assert requests == []


def test_missing_head_sha_exits_1(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    requests = _install_urlopen(monkeypatch)
    argv = _argv(tmp_path, "swarm")
    (tmp_path / "pr_summary.json").write_text("{}", encoding="utf-8")

    code, _ = _run(argv)

    assert code == 1
    assert requests == []
