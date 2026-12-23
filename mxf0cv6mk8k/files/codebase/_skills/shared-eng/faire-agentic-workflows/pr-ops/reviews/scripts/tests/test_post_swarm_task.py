"""Tests for post_swarm_task.py.

Cover the contract the YAML op relies on:

  - Empty `conflict/surviving_findings.json` → exit 0, summary
    `{"skipped": true, ...}`, no HTTP call.
  - Non-cursor PR → POST to pr-bot `/external/samurai/append`; payload
    matches pr-bot's existing-PR append contract, auth via `Authorization: Bearer` +
    `PR_BOT_API_KEY`.
  - Cursor-labeled PR → POST to pr-bot `/external/cursor/spawn`; payload
    plus bearer auth via `PR_BOT_API_KEY`.
  - Non-2xx response from the downstream → exit 1 (in the orchestrator,
    `post_swarm_task` sets `on_error: continue` so exit 1 lets
    `post_github_comments` run as a fallback).
  - Missing auth env → exit 1 with a clear error.
  - Source context carries Buildkite identifiers and `triggered_by=faire_review`.
  - Findings render in severity-descending order.
"""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import post_swarm_task
import pytest


def _write_findings(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n", encoding="utf-8"
    )


def _write_pr_summary(
    path: Path,
    *,
    head_sha: str = "abcdef1234567890",
    head_repo_full_name: str = "Faire/backend",
    labels: list[str] | None = None,
    url: str | None = "https://github.com/Faire/backend/pull/259193",
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    summary: dict[str, Any] = {
        "head_sha": head_sha,
        "head_repo_full_name": head_repo_full_name,
        "labels": labels if labels is not None else [],
    }
    if url is not None:
        summary["url"] = url
    path.write_text(json.dumps(summary) + "\n", encoding="utf-8")


def _finding(
    *,
    id: str = "uuid-1",
    file_path: str = "src/app.py",
    line_range: list[int] | None = None,
    description: str = "Guard against None before dereferencing.",
    severity: float = 0.7,
    confidence: float = 0.9,
) -> dict[str, Any]:
    return {
        "id": id,
        "skill_id": "review-logic-correctness",
        "file_path": file_path,
        "line_range": line_range if line_range is not None else [12, 14],
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }


class _FakeResponse:
    """Mimics urlopen() context manager — has .status and .read()."""

    def __init__(
        self, status: int = 200, payload: Any = None, reason: str = "OK"
    ) -> None:
        self.status = status
        self.reason = reason
        self._payload = payload if payload is not None else {}

    def __enter__(self) -> "_FakeResponse":
        return self

    def __exit__(self, *_args: object) -> None:
        return None

    def read(self) -> bytes:
        return json.dumps(self._payload).encode("utf-8")


def _install_urlopen(
    monkeypatch: pytest.MonkeyPatch,
    *,
    response: _FakeResponse | urllib.error.HTTPError | None = None,
) -> list[urllib.request.Request]:
    """Stub urlopen to record calls and return a canned response.

    When `response` is None, returns a generic 200 with empty body so
    happy-path tests can override per-call response by passing
    explicit `_FakeResponse(...)`.
    """
    requests: list[urllib.request.Request] = []

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> _FakeResponse:
        assert timeout == post_swarm_task.HTTP_TIMEOUT_SECONDS
        requests.append(request)
        if response is None:
            return _FakeResponse()
        if isinstance(response, urllib.error.HTTPError):
            raise response
        return response

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    return requests


def _run(argv: list[str]) -> tuple[int, dict[str, Any]]:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_swarm_task.main(argv)
    out = stdout.getvalue()
    return code, json.loads(out) if out.strip() else {}


def _common_argv(
    tmp_path: Path,
    *,
    findings: list[dict[str, Any]] | None = None,
    labels: list[str] | None = None,
    head_sha: str = "abcdef1234567890",
    head_repo_full_name: str = "Faire/backend",
    url: str | None = "https://github.com/Faire/backend/pull/259193",
) -> list[str]:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    pr_summary = tmp_path / "pr_summary.json"
    _write_findings(surviving, findings if findings is not None else [_finding()])
    _write_pr_summary(
        pr_summary,
        head_sha=head_sha,
        head_repo_full_name=head_repo_full_name,
        labels=labels,
        url=url,
    )
    return [
        "--surviving-findings",
        str(surviving),
        "--pr-summary",
        str(pr_summary),
        "--pr-number",
        "259193",
    ]


# ---------------------------------------------------------------------------
# Empty findings
# ---------------------------------------------------------------------------


def _set_samurai_env(
    monkeypatch: pytest.MonkeyPatch, *, api_key: str = "pr-bot-api-key"
) -> None:
    monkeypatch.setenv("PR_BOT_API_KEY", api_key)
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")


def test_empty_findings_skips_post(monkeypatch, tmp_path):
    """No findings → no HTTP call, summary marks skipped=true, exit 0."""
    requests = _install_urlopen(monkeypatch)

    code, summary = _run(_common_argv(tmp_path, findings=[]))

    assert code == 0
    assert summary == {
        "target": "",
        "request_token": "",
        "view_url": "",
        "skipped": True,
        "task_count": 0,
    }
    assert requests == []


# ---------------------------------------------------------------------------
# Samurai route
# ---------------------------------------------------------------------------


def test_samurai_route_payload_and_headers(monkeypatch, tmp_path, caplog):
    """Non-cursor PR → POST to pr-bot `/external/samurai/append` with
    existing-PR fields: UPPER_SNAKE repo, numeric pull_number,
    ADDRESS_REVIEW task_type, and GITHUB_ACTIONS source context."""
    requests = _install_urlopen(
        monkeypatch,
        response=_FakeResponse(
            status=200,
            payload={
                "task": {
                    "request_token": "rt_abc123",
                    "task_token": "tt_456",
                }
            },
        ),
    )
    _set_samurai_env(monkeypatch)
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "build-id-xyz")
    monkeypatch.setenv("BUILDKITE_BUILD_NUMBER", "42")

    with caplog.at_level("INFO"):
        code, summary = _run(
            _common_argv(
                tmp_path,
                findings=[
                    _finding(severity=0.4, description="low-sev"),
                    _finding(severity=0.9, description="high-sev"),
                ],
                head_sha="deadbeefcafe1234",
                head_repo_full_name="Faire/backend",
                labels=["autopilot"],
            )
        )

    assert code == 0
    assert summary["target"] == "samurai"
    assert summary["request_token"] == "rt_abc123"
    assert summary["view_url"] == "https://dev.faire.team/ai/samurai/view/rt_abc123"
    assert summary["skipped"] is False
    assert summary["task_count"] == 2

    assert len(requests) == 1
    req = requests[0]
    assert req.full_url == "https://pr-bot.example/external/samurai/append"
    assert req.get_method() == "POST"
    assert req.headers["Authorization"] == "Bearer pr-bot-api-key"
    assert "X-pr-bot-auth-token" not in req.headers
    assert req.headers["Content-type"] == "application/json"

    payload = json.loads(req.data.decode("utf-8"))
    assert payload["repo"] == "BACKEND"
    assert payload["pull_number"] == 259193
    assert payload["task_type"] == "ADDRESS_REVIEW"
    assert "request_type" not in payload
    assert "task_parameters" not in payload
    assert "idempotence_key" not in payload
    assert "client_driven_id" not in payload
    assert payload["source"] == {
        "source_type": "GITHUB_ACTIONS",
        "source_context": {
            "pull_number": "259193",
            "run_id": "build-id-xyz",
            "run_number": "42",
            "sha": "deadbeefcafe1234",
            "triggered_by": "faire_review",
        },
        "source_assignee_email": "pr-bot@faire.com",
    }
    # Severity-descending render: high-sev appears before low-sev in the bullet list.
    prompt = payload["prompt"]
    assert prompt.startswith(
        "The following is an automated AI code review for pull request "
        "https://github.com/Faire/backend/pull/259193. Address the review"
    )
    assert "Implement the requested fixes" not in prompt
    high_idx = prompt.index("high-sev")
    low_idx = prompt.index("low-sev")
    assert high_idx < low_idx
    message = "\n".join(r.message for r in caplog.records)
    assert "pr-bot Samurai auth env check: PR_BOT_API_KEY_set=True" in message
    assert "pr-bot-api-key" not in message


def test_samurai_route_dash_in_repo_becomes_underscore(monkeypatch, tmp_path):
    """Mirror queue_samurai_task.sh's `tr '-' '_'` step: `Faire/shared-eng`
    must become `SHARED_ENG`, not `SHARED-ENG`."""
    requests = _install_urlopen(
        monkeypatch,
        response=_FakeResponse(payload={"task": {"request_token": "rt"}}),
    )
    _set_samurai_env(monkeypatch)

    code, _ = _run(_common_argv(tmp_path, head_repo_full_name="Faire/shared-eng"))

    assert code == 0
    payload = json.loads(requests[0].data.decode("utf-8"))
    assert payload["repo"] == "SHARED_ENG"


def test_samurai_route_fork_pr_strips_external_owner(monkeypatch, tmp_path):
    """Fork PRs: head_repo_full_name is e.g. `external-user/backend`;
    the Samurai repo enum still expects `BACKEND`."""
    requests = _install_urlopen(
        monkeypatch,
        response=_FakeResponse(payload={"task": {"request_token": "rt"}}),
    )
    _set_samurai_env(monkeypatch)

    code, _ = _run(_common_argv(tmp_path, head_repo_full_name="external-user/backend"))

    assert code == 0
    payload = json.loads(requests[0].data.decode("utf-8"))
    assert payload["repo"] == "BACKEND"


def test_missing_pr_url_is_hard_fail(monkeypatch, tmp_path, caplog):
    """No `url` in pr_summary.json → exit 1 before any task is queued."""
    requests = _install_urlopen(monkeypatch)
    _set_samurai_env(monkeypatch)

    with caplog.at_level("INFO"):
        code, summary = _run(_common_argv(tmp_path, url=None))

    assert code == 1
    assert summary == {}
    assert requests == []
    message = "\n".join(r.message for r in caplog.records)
    assert "`url` is required" in message


def test_samurai_request_token_fallback_to_request_field(monkeypatch, tmp_path):
    """Mirror jq fallback: `.task.request_token // .request.request_token`.
    If `task.request_token` is absent, fall through to `request.request_token`."""
    _install_urlopen(
        monkeypatch,
        response=_FakeResponse(payload={"request": {"request_token": "rt_fallback"}}),
    )
    _set_samurai_env(monkeypatch)

    code, summary = _run(_common_argv(tmp_path))

    assert code == 0
    assert summary["request_token"] == "rt_fallback"
    assert summary["view_url"] == "https://dev.faire.team/ai/samurai/view/rt_fallback"


def test_samurai_response_without_request_token_still_succeeds(monkeypatch, tmp_path):
    """A 2xx response without a parseable request token must NOT fail
    the build — the API call succeeded; the view URL is just unavailable."""
    _install_urlopen(monkeypatch, response=_FakeResponse(payload={"unknown": True}))
    _set_samurai_env(monkeypatch)

    code, summary = _run(_common_argv(tmp_path))

    assert code == 0
    assert summary["target"] == "samurai"
    assert summary["request_token"] == ""
    assert summary["view_url"] == ""
    assert summary["skipped"] is False


def test_samurai_missing_api_key_is_hard_fail(monkeypatch, tmp_path, caplog):
    """No PR_BOT_API_KEY → exit 1 with a clear message; do NOT fall back."""
    monkeypatch.delenv("PR_BOT_API_KEY", raising=False)
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    requests = _install_urlopen(monkeypatch)

    with caplog.at_level("INFO"):
        code, summary = _run(_common_argv(tmp_path))

    assert code == 1
    assert summary == {}
    assert requests == []
    message = "\n".join(r.message for r in caplog.records)
    assert "pr-bot Samurai auth env check: PR_BOT_API_KEY_set=False" in message
    assert "PR_BOT_API_KEY env var" in message


def test_samurai_non_2xx_is_hard_fail(monkeypatch, tmp_path, caplog):
    """A non-2xx must exit 1 rather than returning a soft-fail summary;
    the orchestrator's `post_github_comments` fallback checks
    `not post_swarm_task.success` to run."""
    err = urllib.error.HTTPError(
        url="https://pr-bot.example/external/samurai/append",
        code=500,
        msg="Internal Server Error",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"error": "boom"}'),
    )
    _install_urlopen(monkeypatch, response=err)
    _set_samurai_env(monkeypatch)

    with caplog.at_level("ERROR"):
        code, summary = _run(_common_argv(tmp_path))

    assert code == 1
    assert summary == {}
    assert any("HTTP 500" in r.message for r in caplog.records)


def test_samurai_4xx_is_hard_fail(monkeypatch, tmp_path, caplog):
    err = urllib.error.HTTPError(
        url="https://pr-bot.example/external/samurai/append",
        code=403,
        msg="Forbidden",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"error": "bad secret"}'),
    )
    _install_urlopen(monkeypatch, response=err)
    _set_samurai_env(monkeypatch)

    with caplog.at_level("ERROR"):
        code, _ = _run(_common_argv(tmp_path))

    assert code == 1
    assert any("HTTP 403" in r.message for r in caplog.records)


def test_samurai_404_log_includes_debugging_context(monkeypatch, tmp_path, caplog):
    """A pr-bot 404 should leave enough context in CI logs to tell whether
    the route, base URL, or repo enum was wrong."""
    err = urllib.error.HTTPError(
        url="https://pr-bot.example/external/samurai/append",
        code=404,
        msg="Not Found",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b"Not Found"),
    )
    _install_urlopen(monkeypatch, response=err)
    _set_samurai_env(monkeypatch)
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "build-id-xyz")
    monkeypatch.setenv("BUILDKITE_BUILD_NUMBER", "42")

    with caplog.at_level("ERROR"):
        code, summary = _run(
            _common_argv(
                tmp_path,
                head_sha="deadbeefcafe1234",
                head_repo_full_name="Faire/shared-eng",
            )
        )

    assert code == 1
    assert summary == {}
    message = "\n".join(r.message for r in caplog.records)
    assert "pr-bot samurai task request failed: HTTP 404 Not Found" in message
    assert "endpoint='https://pr-bot.example/external/samurai/append'" in message
    assert "pr_number=259193" in message
    assert "repo='SHARED_ENG'" in message
    assert "head_repo_full_name='Faire/shared-eng'" in message
    assert "head_sha='deadbeefcafe1234'" in message
    assert "build_id='build-id-xyz'" in message
    assert "build_number='42'" in message
    assert "response_body='Not Found'" in message


def test_samurai_network_error_is_hard_fail(monkeypatch, tmp_path, caplog):
    """A URLError (DNS / connection refused / timeout) must hard-fail."""

    def fake_urlopen(request, timeout):  # type: ignore[no-untyped-def]
        raise urllib.error.URLError("connection refused")

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    _set_samurai_env(monkeypatch)

    with caplog.at_level("ERROR"):
        code, _ = _run(_common_argv(tmp_path))

    assert code == 1
    message = "\n".join(r.message for r in caplog.records)
    assert "connection refused" in message
    assert "endpoint='https://pr-bot.example/external/samurai/append'" in message
    assert f"timeout_seconds={post_swarm_task.HTTP_TIMEOUT_SECONDS}" in message


# ---------------------------------------------------------------------------
# Cursor route
# ---------------------------------------------------------------------------


def test_cursor_route_payload_and_headers(monkeypatch, tmp_path):
    """PR labeled `cursor` → POST to pr-bot.faire.team. Payload matches
    Cursor spawn shape: bare repo short-name, integer pull_number, no
    source_context, no client_driven_id."""
    requests = _install_urlopen(monkeypatch, response=_FakeResponse(status=200))
    monkeypatch.setenv("PR_BOT_API_KEY", "pr-bot-api-key")
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")

    code, summary = _run(
        _common_argv(
            tmp_path,
            head_repo_full_name="Faire/frontend",
            labels=["autopilot", "cursor"],
        )
    )

    assert code == 0
    assert summary == {
        "target": "cursor",
        "request_token": "",
        "view_url": "",
        "skipped": False,
        "task_count": 1,
    }

    assert len(requests) == 1
    req = requests[0]
    assert req.full_url == "https://pr-bot.example/external/cursor/spawn"
    assert req.headers["Authorization"] == "Bearer pr-bot-api-key"
    assert "X-pr-bot-auth-token" not in req.headers

    payload = json.loads(req.data.decode("utf-8"))
    assert payload == {
        "repo": "frontend",
        "prompt": payload["prompt"],
        "pull_number": 259193,
    }
    # Cursor payload has no client_driven_id / source / task_type fields.
    assert "client_driven_id" not in payload
    assert "source" not in payload
    assert "task_type" not in payload

    # Prompt body still includes the preamble so the cursor agent has
    # the same instruction shape Samurai gets.
    assert payload["prompt"].startswith(
        post_swarm_task._prompt_preamble("https://github.com/Faire/backend/pull/259193")
    )


def test_cursor_route_missing_api_key_is_hard_fail(monkeypatch, tmp_path, caplog):
    monkeypatch.delenv("PR_BOT_API_KEY", raising=False)
    requests = _install_urlopen(monkeypatch)

    with caplog.at_level("INFO"):
        code, summary = _run(_common_argv(tmp_path, labels=["cursor"]))

    assert code == 1
    assert summary == {}
    assert requests == []
    message = "\n".join(r.message for r in caplog.records)
    assert "pr-bot Cursor auth env check: PR_BOT_API_KEY_set=False" in message
    assert "PR_BOT_API_KEY env var" in message


def test_cursor_route_non_2xx_is_hard_fail(monkeypatch, tmp_path, caplog):
    err = urllib.error.HTTPError(
        url="https://pr-bot.example/external/cursor/spawn",
        code=502,
        msg="Bad Gateway",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b"upstream timeout"),
    )
    _install_urlopen(monkeypatch, response=err)
    monkeypatch.setenv("PR_BOT_API_KEY", "pr-bot-api-key")
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")

    with caplog.at_level("ERROR"):
        code, _ = _run(_common_argv(tmp_path, labels=["cursor"]))

    assert code == 1
    message = "\n".join(r.message for r in caplog.records)
    assert "HTTP 502" in message
    assert "endpoint='https://pr-bot.example/external/cursor/spawn'" in message
    assert "response_body='upstream timeout'" in message


# ---------------------------------------------------------------------------
# Misc / unit-level
# ---------------------------------------------------------------------------


def test_route_resolution_cursor_label_wins():
    """`cursor` label takes precedence over any other label, mirroring
    codex-review.yml's `has_cursor_label != 'true'` short-circuit."""
    assert (
        post_swarm_task._resolve_route({"labels": ["autopilot", "cursor"]}) == "cursor"
    )
    assert post_swarm_task._resolve_route({"labels": ["autopilot"]}) == "samurai"
    # Defensive: missing or non-list `labels` falls through to samurai.
    assert post_swarm_task._resolve_route({}) == "samurai"
    assert post_swarm_task._resolve_route({"labels": None}) == "samurai"


def test_format_finding_bullet_handles_single_line():
    finding = {
        "file_path": "src/x.py",
        "line_range": [42, 42],
        "severity": 0.55,
        "description": "Use a constant.",
    }
    bullet = post_swarm_task._format_finding_bullet(finding)
    assert bullet == "- `src/x.py:42` (severity=0.55): Use a constant."


def test_format_finding_bullet_handles_range():
    finding = {
        "file_path": "src/x.py",
        "line_range": [10, 14],
        "severity": 1.0,
        "description": "Consolidate these branches.",
    }
    bullet = post_swarm_task._format_finding_bullet(finding)
    assert bullet == ("- `src/x.py:10-14` (severity=1.00): Consolidate these branches.")


def test_format_finding_bullet_handles_missing_fields():
    """Defensive: missing description / severity / line_range must not
    crash — produce a sensibly-marked bullet so the prompt body still
    builds and the downstream agent at least sees the file path."""
    bullet = post_swarm_task._format_finding_bullet({"file_path": "src/x.py"})
    assert "src/x.py" in bullet
    assert "?" in bullet


def test_format_finding_bullet_uses_structured_fields():
    finding = {
        "file_path": "src/x.py",
        "line_range": [42, 42],
        "severity": 0.5,
        "problem_summary": "The retry is dropped.",
        "action": "Move the return.",
    }
    bullet = post_swarm_task._format_finding_bullet(finding)
    assert bullet == (
        "- `src/x.py:42` (severity=0.50): **Problem:** The retry is dropped."
        "\n\n**Suggested action:** Move the return."
    )


# ---------------------------------------------------------------------------
# Shadow enforcement (VALI-832)
# ---------------------------------------------------------------------------


def _with_skills(
    argv: list[str], tmp_path: Path, skills: list[dict[str, Any]]
) -> list[str]:
    skills_path = tmp_path / "selected_skills_with_review_sets.json"
    skills_path.write_text(json.dumps({"merged_skills": skills}), encoding="utf-8")
    return [*argv, "--skills-path", str(skills_path)]


def test_shadow_only_findings_skip_the_task(monkeypatch, tmp_path):
    """Findings from `shadow` skills never reach the auto-fix task."""
    requests = _install_urlopen(monkeypatch)
    shadow = _finding()
    shadow["skill_id"] = "shadow-review"

    code, summary = _run(
        _with_skills(
            _common_argv(tmp_path, findings=[shadow]),
            tmp_path,
            [{"id": "shadow-review", "enforcement": "shadow"}],
        )
    )

    assert code == 0
    assert summary["skipped"] is True
    assert summary["task_count"] == 0
    assert requests == []


def test_shadow_findings_left_out_of_the_task(monkeypatch, tmp_path):
    requests = _install_urlopen(
        monkeypatch,
        response=_FakeResponse(payload={"task": {"request_token": "rt_1"}}),
    )
    _set_samurai_env(monkeypatch)
    shadow = _finding(id="uuid-shadow", description="SHADOW ONLY")
    shadow["skill_id"] = "shadow-review"
    gate = _finding(id="uuid-gate", description="gate finding")

    code, summary = _run(
        _with_skills(
            _common_argv(tmp_path, findings=[shadow, gate]),
            tmp_path,
            [{"id": "shadow-review", "enforcement": "shadow"}],
        )
    )

    assert code == 0
    assert summary["task_count"] == 1
    assert "SHADOW ONLY" not in requests[0].data.decode("utf-8")  # type: ignore[union-attr]
    assert "gate finding" in requests[0].data.decode("utf-8")  # type: ignore[union-attr]
