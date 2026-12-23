"""Tests for start_warp_triage.py, which hands a logging ticket to a Warp agent."""

import importlib.util
import io
import json
import urllib.error
from pathlib import Path

import pytest

SCRIPT = (
    Path(__file__).parent.parent.parent.parent
    / "faire-agentic-workflows"
    / "ai-executor"
    / "scripts"
    / "start_warp_triage.py"
)
SPEC = importlib.util.spec_from_file_location("start_warp_triage", SCRIPT)
WARP = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(WARP)

SKILL = "Faire/shared-eng:skills/triage-impression-validator-surfaces/SKILL.md"
ARGS = ["--ticket-key", "FD-1", "--skill", SKILL, "--context", "Check: c"]


class _Response(io.BytesIO):
    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class FakeWarp:
    def __init__(self, response=None, error=None):
        self.response = response if response is not None else {"run_id": "run-1"}
        self.error = error
        self.requests = []

    def __call__(self, request, timeout):
        self.requests.append(request)
        if self.error:
            raise self.error
        return _Response(json.dumps(self.response).encode())


def _run(monkeypatch, capsys, fake, args=ARGS, **env):
    monkeypatch.setenv("WARP_API_KEY", "secret")
    monkeypatch.delenv("WARP_ENVIRONMENT_ID", raising=False)
    monkeypatch.delenv("WARP_TEAM_UID", raising=False)
    monkeypatch.delenv("WARP_API_BASE_URL", raising=False)
    for key, value in env.items():
        monkeypatch.setenv(key, value)
    assert WARP.main(args, urlopen=fake) == 0
    return json.loads(capsys.readouterr().out)


def test_starts_one_run_with_the_skill_and_returns(monkeypatch, capsys):
    fake = FakeWarp()
    result = _run(
        monkeypatch, capsys, fake, WARP_ENVIRONMENT_ID="env-1", WARP_TEAM_UID="team-1"
    )

    assert result == {
        "status": "started",
        "run_id": "run-1",
        "message": "Warp run started.",
    }
    assert len(fake.requests) == 1
    request = fake.requests[0]
    assert request.full_url == "https://app.warp.dev/api/v1/agent/runs"
    assert request.get_method() == "POST"
    assert request.get_header("Authorization") == "Bearer secret"
    assert request.get_header("X-warp-team-uid") == "team-1"
    body = json.loads(request.data)
    assert body["skill"] == SKILL
    assert body["interactive"] is False
    assert body["config"] == {"name": WARP.CONFIG_NAME, "environment_id": "env-1"}
    assert body["metadata"] == {"ticket_id": "FD-1", "ticket_source": "jira"}
    assert "jira ticket FD-1" in body["prompt"]
    assert "three-step workflow" in body["prompt"]
    assert "Do not change the ticket's labels" in body["prompt"]
    assert "<inputs>\nCheck: c\n</inputs>" in body["prompt"]


def test_tracker_is_passed_through(monkeypatch, capsys):
    fake = FakeWarp()
    _run(monkeypatch, capsys, fake, [*ARGS, "--tracker", "linear"])

    body = json.loads(fake.requests[0].data)
    assert body["metadata"]["ticket_source"] == "linear"
    assert "linear ticket FD-1" in body["prompt"]


def test_missing_key_starts_nothing(monkeypatch, capsys):
    fake = FakeWarp()
    monkeypatch.delenv("WARP_API_KEY", raising=False)
    assert WARP.main(ARGS, urlopen=fake) == 0
    result = json.loads(capsys.readouterr().out)

    assert result["status"] == "not_configured"
    assert fake.requests == []


@pytest.mark.parametrize(
    "fake",
    [
        FakeWarp(error=urllib.error.HTTPError("u", 401, "Unauthorized", {}, None)),
        FakeWarp(error=urllib.error.URLError("down")),
        FakeWarp(response={"state": "QUEUED"}),
        FakeWarp(response=["not", "an", "object"]),
    ],
    ids=["http-error", "network-error", "no-run-id", "non-object"],
)
def test_failures_are_reported_not_raised(monkeypatch, capsys, fake):
    result = _run(monkeypatch, capsys, fake)

    assert result["status"] == "failed"
    assert result["run_id"] == ""
    assert result["message"]
