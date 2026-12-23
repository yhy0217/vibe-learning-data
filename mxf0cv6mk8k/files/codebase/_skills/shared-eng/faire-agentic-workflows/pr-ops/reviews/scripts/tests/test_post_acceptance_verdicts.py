"""Tests for post_acceptance_verdicts.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import assemble_acceptance_verdicts
import post_acceptance_verdicts
import prepare_concern_representatives
import pytest
import stage_pr_comments
import sweep_low_acceptance


def _write_verdicts(path: Path, verdicts: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"verdicts": verdicts}, indent=2) + "\n", encoding="utf-8"
    )


def _verdict(
    *,
    idx: int = 0,
    comment_id: int = 1234567890,
    comment_author: str = "faire-review[bot]",
    subject_type: str | None = "line",
    path: str | None = "src/foo/Bar.kt",
    actionable: bool = True,
    accepted: bool = True,
    confidence: float = 0.92,
    reasoning: str = "The merge diff replaces the null deref with a let block.",
    judge_model: str = "claude-sonnet-4-6",
    judge_extended_thinking: bool = True,
) -> dict[str, Any]:
    return {
        "idx": idx,
        "comment_id": comment_id,
        "comment_author": comment_author,
        "subject_type": subject_type,
        "path": path,
        "actionable": actionable,
        "accepted": accepted,
        "confidence": confidence,
        "reasoning": reasoning,
        "judge_model": judge_model,
        "judge_extended_thinking": judge_extended_thinking,
    }


def test_build_verdict_rows_maps_full_verdict_into_wire_shape(
    tmp_path: Path,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [_verdict()])

    [row] = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="backend",
        pr_number=264723,
        merge_sha="abcdef1234567890",
        created_at="2026-05-26T12:00:00Z",
    )

    assert row == {
        "repo": "backend",
        "pr_number": 264723,
        "source": "faire-review[bot]",
        "comment_url": (
            "https://github.com/Faire/backend/pull/264723" "#discussion_r1234567890"
        ),
        "path": "src/foo/Bar.kt",
        "merge_sha": "abcdef1234567890",
        "verdict_accepted": True,
        "verdict_confidence": 0.92,
        "verdict_judge_model": "claude-sonnet-4-6",
        "verdict_judge_extended_thinking": True,
        "verdict_actionable": True,
        "verdict_reasoning": "The merge diff replaces the null deref with a let block.",
        "created_at": "2026-05-26T12:00:00Z",
    }


def test_build_verdict_rows_uses_issuecomment_anchor_for_general_pr_comments(
    tmp_path: Path,
) -> None:
    """General (issue-level) PR comments deep-link via `#issuecomment-<id>`
    and emit an empty `path` because they have no file anchor."""
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(
        verdicts_path,
        [
            _verdict(
                comment_id=9876543210,
                comment_author="chatgpt-codex-connector[bot]",
                subject_type=None,
                path=None,
            ),
        ],
    )

    [row] = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="backend",
        pr_number=123,
        merge_sha="abcdef1234567890",
        created_at="2026-05-26T12:00:00Z",
    )

    assert row["comment_url"] == (
        "https://github.com/Faire/backend/pull/123#issuecomment-9876543210"
    )
    assert row["path"] == ""
    assert row["source"] == "chatgpt-codex-connector[bot]"


def test_build_verdict_rows_uses_discussion_anchor_for_file_level_comments(
    tmp_path: Path,
) -> None:
    """File-level review comments (`subject_type: "file"`) also use the
    `#discussion_r<id>` anchor — same as line-level review comments."""
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(
        verdicts_path,
        [_verdict(subject_type="file", path="src/foo/Bar.kt")],
    )

    [row] = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="backend",
        pr_number=264723,
        merge_sha="abcdef1234567890",
        created_at="2026-05-26T12:00:00Z",
    )

    assert row["comment_url"].endswith("#discussion_r1234567890")
    assert row["path"] == "src/foo/Bar.kt"


def test_build_verdict_rows_rejects_out_of_range_confidence(tmp_path: Path) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [_verdict(confidence=1.5)])

    with pytest.raises(ValueError, match="confidence"):
        post_acceptance_verdicts.build_verdict_rows(
            verdicts_path=verdicts_path,
            repo="backend",
            pr_number=123,
            merge_sha="abcdef1234567890",
            created_at="2026-05-26T12:00:00Z",
        )


def test_build_verdict_rows_rejects_missing_reasoning(tmp_path: Path) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    verdict = _verdict()
    verdict.pop("reasoning")
    _write_verdicts(verdicts_path, [verdict])

    with pytest.raises(ValueError, match="reasoning"):
        post_acceptance_verdicts.build_verdict_rows(
            verdicts_path=verdicts_path,
            repo="backend",
            pr_number=123,
            merge_sha="abcdef1234567890",
            created_at="2026-05-26T12:00:00Z",
        )


def test_build_verdict_rows_rejects_missing_comment_id(tmp_path: Path) -> None:
    """The comment_id is mandatory because `comment_url` (the join key into
    `pr_review_comments`) is derived from it. Missing comment_id ⇒ no join key."""
    verdicts_path = tmp_path / "verdicts.json"
    verdict = _verdict()
    verdict.pop("comment_id")
    _write_verdicts(verdicts_path, [verdict])

    with pytest.raises(ValueError, match="comment_id"):
        post_acceptance_verdicts.build_verdict_rows(
            verdicts_path=verdicts_path,
            repo="backend",
            pr_number=123,
            merge_sha="abcdef1234567890",
            created_at="2026-05-26T12:00:00Z",
        )


def test_build_verdict_rows_rejects_unknown_subject_type(tmp_path: Path) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [_verdict(subject_type="unexpected")])

    with pytest.raises(ValueError, match="subject_type"):
        post_acceptance_verdicts.build_verdict_rows(
            verdicts_path=verdicts_path,
            repo="backend",
            pr_number=123,
            merge_sha="abcdef1234567890",
            created_at="2026-05-26T12:00:00Z",
        )


def test_main_requires_token_but_defaults_api_base_url(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    caplog: pytest.LogCaptureFixture,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [])
    monkeypatch.delenv("PR_BOT_API_BASE_URL", raising=False)
    monkeypatch.delenv("PR_BOT_AUTH_TOKEN", raising=False)

    with caplog.at_level("ERROR"):
        code = post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
                "--sha",
                "abcdef1234567890",
            ]
        )

    assert code == 1
    assert any("PR_BOT_AUTH_TOKEN" in r.message for r in caplog.records)
    assert not any("PR_BOT_API_BASE_URL" in r.message for r in caplog.records)


def test_main_batches_posts_and_aggregates_response(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(
        verdicts_path,
        [_verdict(idx=i, comment_id=1000 + i) for i in range(501)],
    )
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret-token")
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "bk-build-456")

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
        count = len(body["verdicts"])
        return FakeResponse({"received": count, "emitted": count, "dropped": 0})

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "production",
                "--created-at",
                "2026-05-26T12:00:00Z",
            ]
        )

    assert code == 0
    assert len(requests) == 2
    assert requests[0].full_url == (
        "https://pr-bot.example/external/pr-review-comments/verdicts"
    )
    assert requests[0].headers["X-pr-bot-auth-token"] == "secret-token"
    first_batch = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    second_batch = json.loads(requests[1].data.decode("utf-8"))  # type: ignore[union-attr]
    assert len(first_batch["verdicts"]) == 500
    assert len(second_batch["verdicts"]) == 1
    # Every row carries the new wire-shape fields.
    for row in first_batch["verdicts"]:
        assert set(row.keys()) == {
            "repo",
            "pr_number",
            "source",
            "comment_url",
            "path",
            "merge_sha",
            "verdict_accepted",
            "verdict_confidence",
            "verdict_judge_model",
            "verdict_judge_extended_thinking",
            "verdict_actionable",
            "verdict_reasoning",
            "created_at",
        }
        assert row["comment_url"].startswith(
            "https://github.com/Faire/backend/pull/264723#discussion_r"
        )

    summary = json.loads(stdout.getvalue())
    assert summary == {
        "run_id": "bk-build-456",
        "run_mode": "production",
        "sent": 501,
        "batches": 2,
        "received": 501,
        "emitted": 501,
        "dropped": 0,
        "local_failed": 0,
    }


def test_main_reads_sha_from_pr_summary_when_sha_omitted(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    summary_path = tmp_path / "pr_summary.json"
    _write_verdicts(verdicts_path, [_verdict()])
    summary_path.write_text(
        json.dumps({"head_sha": "1234567890abcdef"}) + "\n", encoding="utf-8"
    )
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret-token")

    captured: list[str] = []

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
        captured.append(body["verdicts"][0]["merge_sha"])
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--pr-summary",
                str(summary_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
            ]
        )
        == 0
    )
    assert captured == ["1234567890abcdef"]


def test_main_returns_1_on_api_failure(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [_verdict()])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.URLError("connection refused")

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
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
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [_verdict()])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.HTTPError(
            request.full_url,
            500,
            "Server Error",
            hdrs=None,
            fp=None,
        )

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    assert (
        post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
                "--sha",
                "abcdef1234567890",
            ]
        )
        == 1
    )


def test_main_handles_empty_verdicts_set(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [])
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret-token")

    # urlopen must not be called when there are zero verdict rows.
    def explode(*_args: object, **_kwargs: object) -> object:
        raise AssertionError("urlopen should not be called with empty verdicts")

    monkeypatch.setattr(urllib.request, "urlopen", explode)

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_acceptance_verdicts.main(
            [
                "--verdicts",
                str(verdicts_path),
                "--repo",
                "backend",
                "--pr-number",
                "264723",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "production",
            ]
        )

    assert code == 0
    summary = json.loads(stdout.getvalue())
    assert summary["sent"] == 0
    assert summary["batches"] == 0


def test_positive_int_accepts_whole_number_float_string() -> None:
    """The agent runtime renders `pr_number` (declared `type: number`) as a
    float string like `'264804.0'`. The poster must accept it — every
    executor run otherwise judges the PR, then dies at the post step with
    `--pr-number: expected integer, got '<n>.0'`."""
    assert post_acceptance_verdicts._positive_int("264804.0") == 264804
    assert post_acceptance_verdicts._positive_int("264804") == 264804


def test_positive_int_rejects_non_whole_and_non_positive() -> None:
    import argparse

    for bad in ("264804.5", "0", "0.0", "-1", "-3.0", "abc", ""):
        with pytest.raises(argparse.ArgumentTypeError):
            post_acceptance_verdicts._positive_int(bad)


def test_build_verdict_rows_sends_both_comment_url_and_finding_id_for_pr_comment(
    tmp_path: Path,
) -> None:
    finding_id = "997293fe-ede8-458e-824c-0d241cf7ef00"
    verdict = {**_verdict(), "finding_id": finding_id}
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, [verdict])

    [row] = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="backend",
        pr_number=264723,
        merge_sha="abcdef1234567890",
        created_at="2026-05-26T12:00:00Z",
    )

    assert row["comment_url"] == (
        "https://github.com/Faire/backend/pull/264723#discussion_r1234567890"
    )
    assert row["finding_id"] == finding_id


def test_post_verdicts_keeps_pr_comment_with_finding_id_in_comment_batch(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    comment_row = {
        "source": "faire-review[bot]",
        "comment_url": "https://github.com/Faire/backend/pull/264723#discussion_r101",
        "finding_id": "997293fe-ede8-458e-824c-0d241cf7ef00",
    }
    local_row = {
        "source": "faire-review-local",
        "finding_id": "11111111-1111-4111-8111-111111111111",
    }
    batches_seen: list[list[dict[str, Any]]] = []

    def _fake_post(batch: list[dict[str, Any]], **kwargs: Any) -> None:
        batches_seen.append(batch)
        if any("comment_url" not in row for row in batch):
            raise urllib.error.HTTPError("u", 400, "Bad Request", {}, io.BytesIO(b""))  # type: ignore[arg-type]
        kwargs["summary"]["received"] += len(batch)
        kwargs["summary"]["emitted"] += len(batch)

    monkeypatch.setattr(post_acceptance_verdicts, "_post_batch", _fake_post)
    summary = post_acceptance_verdicts.post_verdicts(
        rows=[local_row, comment_row],
        api_base_url="https://pr-bot.example",
        token="secret-token",
        run_id="r",
        run_mode="production",
    )

    assert batches_seen == [[comment_row], [local_row]]
    assert summary["emitted"] == 1
    assert summary["local_failed"] == 1

    # A failure on a PR comment batch that carries finding_id must still raise
    # rather than being swallowed into local_failed.
    def _fail_all(_batch: list[dict[str, Any]], **_kwargs: Any) -> None:
        raise urllib.error.HTTPError("u", 500, "Server Error", {}, io.BytesIO(b""))  # type: ignore[arg-type]

    monkeypatch.setattr(post_acceptance_verdicts, "_post_batch", _fail_all)
    with pytest.raises(urllib.error.HTTPError):
        post_acceptance_verdicts.post_verdicts(
            rows=[comment_row],
            api_base_url="https://pr-bot.example",
            token="secret-token",
            run_id="r",
            run_mode="production",
        )


def test_pr_comment_finding_id_round_trip_preserves_sweep_comment_url(
    tmp_path: Path,
) -> None:
    finding_id = "997293fe-ede8-458e-824c-0d241cf7ef00"
    body = (
        "Avoid bare except.\n\n"
        "---\n"
        "*Generated by Faire Review*\n\n"
        f"[//]: # (faire-review-finding-id: {finding_id})\n"
        "[//]: # (faire-review-skill-id: languages-python)\n"
        "[//]: # (faire-review-bot)\n"
    )
    staged = stage_pr_comments.stage_comments(
        {
            "review_comments": [
                {
                    "id": 4701932345,
                    "path": "src/a.py",
                    "line": 12,
                    "original_line": 12,
                    "body": body,
                    "author": "faire-review[bot]",
                    "outdated": False,
                    "subject_type": "line",
                }
            ],
            "issue_comments": [],
        }
    )
    comments = [{**c, "idx": i} for i, c in enumerate(staged)]
    concerns = prepare_concern_representatives.build_concerns(comments, [])

    concern_map = tmp_path / "concern_map.json"
    concern_map.write_text(json.dumps({"concerns": concerns}), encoding="utf-8")
    primary_dir = tmp_path / "acceptance"
    primary_dir.mkdir()
    (primary_dir / "0.json").write_text(
        json.dumps(
            {
                "actionable": True,
                "addressed_level": "none",
                "confidence": 0.91,
                "reasoning": "Bare except remains in the merged diff.",
            }
        ),
        encoding="utf-8",
    )

    assembled = assemble_acceptance_verdicts.assemble(
        concern_map_path=concern_map,
        primary_dir=primary_dir,
        regraded_dir=tmp_path / "acceptance_regraded",
    )
    verdicts_path = tmp_path / "verdicts.json"
    _write_verdicts(verdicts_path, assembled["verdicts"])

    [wire_row] = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="backend",
        pr_number=264723,
        merge_sha="abcdef1234567890",
        created_at="2026-11-25T12:00:00Z",
    )

    assert wire_row["finding_id"] == finding_id
    assert wire_row["comment_url"] == (
        "https://github.com/Faire/backend/pull/264723#discussion_r4701932345"
    )
    assert sweep_low_acceptance._COMMENT_URL_RE.match(wire_row["comment_url"])

    plan = sweep_low_acceptance.build_plan(
        [
            {
                "comment_url": wire_row["comment_url"],
                "posted_at": "2026-11-25T11:00:00",
                "verdict_actionable": wire_row["verdict_actionable"],
                "verdict_addressed_level": wire_row["verdict_addressed_level"],
                "source_skill": "languages-python",
                "finding_id": wire_row["finding_id"],
                "body": body,
            }
        ],
        always_review=set(),
        min_posted=1,
        min_judged=1,
    )
    [skill] = plan["skills"]
    assert skill["triggered"] is True
    assert skill["comments"][0]["url"] == wire_row["comment_url"]
    assert skill["comments"][0]["finding_id"] == finding_id
