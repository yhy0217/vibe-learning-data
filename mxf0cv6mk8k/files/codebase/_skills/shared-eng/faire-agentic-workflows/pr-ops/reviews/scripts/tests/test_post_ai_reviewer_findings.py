"""Tests for post_ai_reviewer_findings.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import post_ai_reviewer_findings
import pytest


def _write_payload(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n", encoding="utf-8"
    )


def _finding(
    *,
    id: str,
    file_path: str = "src/app.py",
    line_range: list[int] | None = None,
    description: str = "Guard against None before dereferencing.",
    skill_id: str = "python-nullability",
    confidence: float = 0.9,
    severity: float = 0.7,
) -> dict[str, Any]:
    return {
        "id": id,
        "skill_id": skill_id,
        "triggered_by": ["file:src/app.py"],
        "file_path": file_path,
        "line_range": line_range if line_range is not None else [12, 14],
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }


def test_build_api_findings_maps_survivors_and_filtered_trace_metadata(
    tmp_path: Path,
) -> None:
    surviving_path = tmp_path / "conflict" / "surviving_findings.json"
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    _write_payload(
        surviving_path,
        [
            {
                **_finding(id="11111111-1111-4111-8111-111111111111"),
                "debug_reason": "Changed code can pass None.",
                "grader_reason": "Verified at cited lines.",
            }
        ],
    )
    _write_payload(
        filtered_path,
        [
            {
                **_finding(
                    id="22222222-2222-4222-8222-222222222222",
                    line_range=[20, 20],
                    description="Duplicate issue.",
                ),
                "grading_outcome": "filtered_dedup",
                "dedup_reason": "Duplicates an existing PR comment.",
                "dedup_canonical_id": "11111111-1111-4111-8111-111111111111",
            }
        ],
    )

    rows = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="build-123",
        run_mode="shadow",
        created_at="2026-05-07T14:00:00Z",
    )

    assert rows == [
        {
            "finding_id": "11111111-1111-4111-8111-111111111111",
            "run_id": "build-123",
            "run_mode": "shadow",
            "posted": True,
            "post_decision_reason": "posted",
            "repo": "frontend",
            "pr_number": 123,
            "sha": "abcdef1234567890",
            "path": "src/app.py",
            "start_line": 12,
            "end_line": 14,
            "source_skill": "python-nullability",
            "comment": "Guard against None before dereferencing.",
            "confidence": 0.9,
            "severity": 0.7,
            "created_at": "2026-05-07T14:00:00Z",
            "data": {
                "triggered_by": ["file:src/app.py"],
                "debug_reason": "Changed code can pass None.",
                "grader_reason": "Verified at cited lines.",
            },
        },
        {
            "finding_id": "22222222-2222-4222-8222-222222222222",
            "run_id": "build-123",
            "run_mode": "shadow",
            "posted": False,
            "post_decision_reason": "filtered_dedup",
            "repo": "frontend",
            "pr_number": 123,
            "sha": "abcdef1234567890",
            "path": "src/app.py",
            "start_line": 20,
            "end_line": 20,
            "source_skill": "python-nullability",
            "comment": "Duplicate issue.",
            "confidence": 0.9,
            "severity": 0.7,
            "created_at": "2026-05-07T14:00:00Z",
            "data": {
                "triggered_by": ["file:src/app.py"],
                "grading_outcome": "filtered_dedup",
                "dedup_reason": "Duplicates an existing PR comment.",
                "dedup_canonical_id": "11111111-1111-4111-8111-111111111111",
            },
        },
    ]


@pytest.mark.parametrize("raw_outcome", ["unknown_reason", None])
def test_build_api_findings_buckets_unknown_filtered_outcome(
    tmp_path: Path, raw_outcome: str | None
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(surviving_path, [])
    _write_payload(
        filtered_path,
        [
            {
                **_finding(id="33333333-3333-4333-8333-333333333333"),
                "grading_outcome": raw_outcome,
            }
        ],
    )

    findings = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="run-1",
        run_mode="shadow",
        created_at="2026-05-07T14:00:00Z",
    )

    assert len(findings) == 1
    assert findings[0]["posted"] is False
    assert findings[0]["post_decision_reason"] == "filtered_unknown"


def test_build_api_findings_coerces_skill_contravention_filter_for_posting(
    tmp_path: Path,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(surviving_path, [])
    _write_payload(
        filtered_path,
        [
            {
                **_finding(id="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"),
                "grading_outcome": "filtered_skill_contravention",
                "contravened_skill_id": "review-policy",
                "skill_contravention_reason": "Finding asks for a prohibited review action.",
            }
        ],
    )

    rows = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="run-1",
        run_mode="shadow",
        created_at="2026-05-07T14:00:00Z",
    )

    assert len(rows) == 1
    assert rows[0]["posted"] is False
    assert rows[0]["post_decision_reason"] == "conflict_suppressed"
    assert rows[0]["data"] == {
        "triggered_by": ["file:src/app.py"],
        "grading_outcome": "filtered_skill_contravention",
        "contravened_skill_id": "review-policy",
        "skill_contravention_reason": "Finding asks for a prohibited review action.",
    }


def test_build_api_findings_uses_lenient_scores_for_filtered_findings(
    tmp_path: Path,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(surviving_path, [])
    _write_payload(
        filtered_path,
        [
            {
                **_finding(id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
                "confidence": "not-a-number",
                "severity": 1.5,
                "grading_outcome": "filtered_threshold",
            }
        ],
    )

    rows = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="run-1",
        run_mode="shadow",
        created_at="2026-05-07T14:00:00Z",
    )

    assert len(rows) == 1
    assert rows[0]["confidence"] == 0.0
    assert rows[0]["severity"] == 1.0


def test_build_api_findings_composes_comment_and_traces_structured_fields(
    tmp_path: Path,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    finding = _finding(id="55555555-5555-4555-8555-555555555555")
    del finding["description"]
    finding["problem_summary"] = "`user` can be None here."
    finding["problem_details"] = "The caller passes None on logout."
    finding["action"] = "Return early when `user` is None."
    _write_payload(surviving_path, [finding])
    _write_payload(filtered_path, [])

    [row] = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="run-1",
        run_mode="shadow",
        created_at="2026-05-07T14:00:00Z",
    )

    assert row["comment"] == (
        "**Problem:** `user` can be None here.\n\n"
        "**Description:** The caller passes None on logout.\n\n"
        "**Suggested action:** Return early when `user` is None."
    )
    assert row["data"] == {
        "problem_summary": "`user` can be None here.",
        "problem_details": "The caller passes None on logout.",
        "action": "Return early when `user` is None.",
        "triggered_by": ["file:src/app.py"],
    }


def test_build_api_findings_carries_the_review_engine_trace_in_data(
    tmp_path: Path,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    trace = {
        "run_id": "engine-run",
        "lens": "review-retries",
        "model": "anthropic/claude-sonnet-5-5",
        "prompt_hash": "sha256:" + "0" * 64,
    }
    finding = _finding(id="66666666-6666-4666-8666-666666666666")
    finding["engine_trace"] = trace
    _write_payload(surviving_path, [finding])
    _write_payload(filtered_path, [])

    [row] = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="engine-run",
        run_mode="production",
        created_at="2026-05-07T14:00:00Z",
    )

    assert row["run_mode"] == "production"
    assert row["data"]["engine_trace"] == trace


def test_build_api_findings_rejects_finding_without_text(tmp_path: Path) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="66666666-6666-4666-8666-666666666666", description="")],
    )
    _write_payload(filtered_path, [])

    with pytest.raises(ValueError, match="problem_summary"):
        post_ai_reviewer_findings.build_api_findings(
            surviving_findings_path=surviving_path,
            filtered_findings_path=filtered_path,
            repo="frontend",
            pr_number=123,
            sha="abcdef1234567890",
            run_id="run-1",
            run_mode="shadow",
            created_at="2026-05-07T14:00:00Z",
        )


def test_build_api_findings_rejects_invalid_line_range(tmp_path: Path) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="44444444-4444-4444-8444-444444444444", line_range=[14, 12])],
    )
    _write_payload(filtered_path, [])

    with pytest.raises(ValueError, match="end_line"):
        post_ai_reviewer_findings.build_api_findings(
            surviving_findings_path=surviving_path,
            filtered_findings_path=filtered_path,
            repo="frontend",
            pr_number=123,
            sha="abcdef1234567890",
            run_id="run-1",
            run_mode="shadow",
            created_at="2026-05-07T14:00:00Z",
        )


def test_main_requires_api_url_and_key(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    caplog: pytest.LogCaptureFixture,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(surviving_path, [])
    _write_payload(filtered_path, [])
    monkeypatch.delenv("PR_BOT_API_BASE_URL", raising=False)
    monkeypatch.delenv("PR_BOT_API_KEY", raising=False)

    with caplog.at_level("ERROR"):
        code = post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
            ]
        )

    assert code == 1
    assert any("PR_BOT_API_BASE_URL" in record.message for record in caplog.records)


def test_main_batches_posts_and_aggregates_response(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [
            _finding(
                id=f"aaaaaaaa-aaaa-4aaa-8aaa-{idx:012d}",
                description=f"Issue {idx}",
            )
            for idx in range(501)
        ],
    )
    _write_payload(filtered_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "bk-build-123")

    requests: list[urllib.request.Request] = []

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __init__(self, payload: dict[str, int]) -> None:
            self._payload = payload

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps(self._payload).encode("utf-8")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        assert timeout == 30
        requests.append(request)
        body = json.loads(request.data.decode("utf-8"))  # type: ignore[union-attr]
        count = len(body["findings"])
        return FakeResponse({"received": count, "emitted": count - 1, "dropped": 1})

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "shadow",
                "--created-at",
                "2026-05-07T14:00:00Z",
            ]
        )

    assert code == 0
    assert len(requests) == 2
    assert requests[0].full_url == (
        "https://pr-bot.example/external/ai-reviewer/findings"
    )
    assert requests[0].headers["Authorization"] == "Bearer secret-token"
    assert "X-pr-bot-auth-token" not in requests[0].headers
    assert len(json.loads(requests[0].data.decode("utf-8"))["findings"]) == 500  # type: ignore[union-attr]
    assert len(json.loads(requests[1].data.decode("utf-8"))["findings"]) == 1  # type: ignore[union-attr]
    assert json.loads(stdout.getvalue()) == {
        "run_id": "bk-build-123",
        "run_mode": "shadow",
        "sent": 501,
        "batches": 2,
        "received": 501,
        "emitted": 499,
        "dropped": 2,
    }


def test_main_reads_sha_from_pr_summary_when_sha_omitted(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    summary_path = tmp_path / "pr_summary.json"
    _write_payload(
        surviving_path,
        [_finding(id="77777777-7777-4777-8777-777777777777")],
    )
    _write_payload(filtered_path, [])
    summary_path.write_text(
        json.dumps({"head_sha": "1234567890abcdef"}) + "\n",
        encoding="utf-8",
    )
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    captured_sha: list[str] = []

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        body = json.loads(request.data.decode("utf-8"))  # type: ignore[union-attr]
        captured_sha.append(body["findings"][0]["sha"])
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--pr-summary",
                str(summary_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
            ]
        )
        == 0
    )
    assert captured_sha == ["1234567890abcdef"]


def test_main_prefers_cli_run_id_over_buildkite(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="88888888-8888-4888-8888-888888888888")],
    )
    _write_payload(filtered_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "bk-build-should-not-win")

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    monkeypatch.setattr(
        urllib.request,
        "urlopen",
        lambda _request, timeout: FakeResponse(),
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
                "--run-id",
                "explicit-run-id",
            ]
        )

    assert code == 0
    assert json.loads(stdout.getvalue())["run_id"] == "explicit-run-id"


def test_main_uses_uuid_run_id_when_no_explicit_or_buildkite_id(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="99999999-9999-4999-8999-999999999999")],
    )
    _write_payload(filtered_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    monkeypatch.delenv("BUILDKITE_BUILD_ID", raising=False)
    monkeypatch.setattr(
        post_ai_reviewer_findings.uuid,
        "uuid4",
        lambda: "uuid-run-id",
    )

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    monkeypatch.setattr(
        urllib.request,
        "urlopen",
        lambda _request, timeout: FakeResponse(),
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
            ]
        )

    assert code == 0
    assert json.loads(stdout.getvalue())["run_id"] == "uuid-run-id"


def test_main_returns_1_on_api_failure(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="55555555-5555-4555-8555-555555555555")],
    )
    _write_payload(filtered_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.URLError("connection refused")

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
            ]
        )
        == 1
    )


def test_main_returns_1_on_non_2xx_response(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [_finding(id="66666666-6666-4666-8666-666666666666")],
    )
    _write_payload(filtered_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.HTTPError(
            request.full_url,
            401,
            "Unauthorized",
            hdrs=None,
            fp=None,
        )

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
            ]
        )
        == 1
    )


def test_parse_response_diagnostic_includes_status_content_type_body_preview() -> None:
    """A non-JSON body must surface status, content-type, and a body preview.

    Production hit ``ERROR API response was not valid JSON`` with no
    diagnostic context, making it impossible to tell whether pr-bot returned
    an empty 204, an HTML error page, or something else. The diagnostic must
    surface enough metadata that the next failure tells us what is actually
    coming back.
    """
    html_body = b"<html><body>Bad Gateway</body></html>"
    with pytest.raises(ValueError, match="API response was not valid JSON") as excinfo:
        post_ai_reviewer_findings._parse_response(
            html_body,
            status=502,
            content_type="text/html; charset=utf-8",
        )
    message = str(excinfo.value)
    assert "status=502" in message
    assert "text/html" in message
    assert f"body_len={len(html_body)}" in message
    assert "Bad Gateway" in message


def test_parse_response_diagnostic_handles_empty_body() -> None:
    """A 204-style empty body must still surface status and body_len=0."""
    with pytest.raises(ValueError, match="API response was not valid JSON") as excinfo:
        post_ai_reviewer_findings._parse_response(
            b"",
            status=204,
            content_type=None,
        )
    message = str(excinfo.value)
    assert "status=204" in message
    assert "body_len=0" in message


def test_parse_response_diagnostic_truncates_long_body() -> None:
    """Body preview must be truncated and marked so logs aren't flooded."""
    long_body = b"x" * 5000
    with pytest.raises(ValueError, match="API response was not valid JSON") as excinfo:
        post_ai_reviewer_findings._parse_response(
            long_body,
            status=200,
            content_type="text/plain",
        )
    message = str(excinfo.value)
    assert "body_len=5000" in message
    assert "truncated" in message


def test_parse_response_diagnostic_on_non_object_root() -> None:
    """A valid JSON array (not an object) also surfaces the diagnostic."""
    array_body = b"[1, 2, 3]"
    with pytest.raises(
        ValueError, match="API response root must be a JSON object"
    ) as excinfo:
        post_ai_reviewer_findings._parse_response(
            array_body,
            status=200,
            content_type="application/json",
        )
    message = str(excinfo.value)
    assert "status=200" in message
    assert "body_len=9" in message


def test_build_api_findings_marks_shadow_skill_rows_as_shadow(tmp_path: Path) -> None:
    """In a production run, rows from `shadow` skills (VALI-832) are sent with
    run_mode shadow, surviving and filtered alike; other rows keep the run's."""
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    _write_payload(
        surviving_path,
        [
            _finding(id="11111111-1111-4111-8111-111111111111", skill_id="gate-review"),
            _finding(
                id="22222222-2222-4222-8222-222222222222", skill_id="ns/shadow-review"
            ),
        ],
    )
    _write_payload(
        filtered_path,
        [
            {
                **_finding(
                    id="33333333-3333-4333-8333-333333333333",
                    skill_id="ns/shadow-review",
                ),
                "grading_outcome": "filtered_grader",
            }
        ],
    )

    rows = post_ai_reviewer_findings.build_api_findings(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="run-1",
        run_mode="production",
        created_at="2026-05-07T14:00:00Z",
        shadow_skill_ids=frozenset({"ns/shadow-review", "ns_shadow-review"}),
    )

    by_id = {row["finding_id"]: row for row in rows}
    assert by_id["11111111-1111-4111-8111-111111111111"]["run_mode"] == "production"
    shadow_survivor = by_id["22222222-2222-4222-8222-222222222222"]
    assert shadow_survivor["run_mode"] == "shadow"
    assert shadow_survivor["posted"] is True
    assert by_id["33333333-3333-4333-8333-333333333333"]["run_mode"] == "shadow"
    assert all(row["run_id"] == "run-1" for row in rows)


def test_main_reads_shadow_skills_from_skills_path(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    skills_path = tmp_path / "selected_skills_with_review_sets.json"
    _write_payload(
        surviving_path,
        [
            _finding(id="11111111-1111-4111-8111-111111111111", skill_id="gate-review"),
            _finding(
                id="22222222-2222-4222-8222-222222222222", skill_id="shadow-review"
            ),
        ],
    )
    _write_payload(filtered_path, [])
    skills_path.write_text(
        json.dumps(
            {
                "merged_skills": [
                    {"id": "gate-review", "enforcement": "gate"},
                    {"id": "shadow-review", "enforcement": "shadow"},
                ]
            }
        ),
        encoding="utf-8",
    )
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    sent: list[dict[str, Any]] = []

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 2, "emitted": 2, "dropped": 0}).encode()

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        sent.extend(json.loads(request.data.decode("utf-8"))["findings"])  # type: ignore[union-attr]
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    with redirect_stdout(io.StringIO()):
        code = post_ai_reviewer_findings.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "production",
                "--run-id",
                "run-1",
                "--skills-path",
                str(skills_path),
            ]
        )

    assert code == 0
    assert {row["source_skill"]: row["run_mode"] for row in sent} == {
        "gate-review": "production",
        "shadow-review": "shadow",
    }
