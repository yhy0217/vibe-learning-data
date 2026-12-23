"""Tests for reemit_same_head_review.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

import approve_pr
import comment_signature
import fetch_pr_metadata
import pytest
import reemit_same_head_review


class FakeResponse:
    def __init__(self, status: int = 200, payload: Any = None) -> None:
        self.status = status
        self._payload = payload if payload is not None else {"id": 4242}

    def __enter__(self) -> FakeResponse:
        return self

    def __exit__(self, *_args: object) -> None:
        return None

    def read(self) -> bytes:
        return json.dumps(self._payload).encode("utf-8")


def _install_recorder(
    monkeypatch: pytest.MonkeyPatch,
    *,
    responses: (
        dict[tuple[str, str], FakeResponse | urllib.error.HTTPError] | None
    ) = None,
) -> list[urllib.request.Request]:
    recorded: list[urllib.request.Request] = []
    canned = responses or {}

    def _urlopen(req: urllib.request.Request, *args: object, **kwargs: object):
        recorded.append(req)
        method = req.get_method()
        url = req.full_url
        for (m, substr), resp in canned.items():
            if m == method and substr in url:
                if isinstance(resp, urllib.error.HTTPError):
                    raise resp
                return resp
        if method == "GET":
            return FakeResponse(200, [])
        return FakeResponse(200, {"id": 1})

    monkeypatch.setattr(urllib.request, "urlopen", _urlopen)
    return recorded


def _write_summary(
    path: Path,
    *,
    head_sha: str = "abc1234deadbeef",
    kind: str = "approval",
    parent_url: str | None = "https://github.com/o/r/pull/1#pullrequestreview-9",
    already_reviewed: bool = True,
    needs_reemission: bool = True,
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(
            {
                "head_sha": head_sha,
                "already_reviewed": already_reviewed,
                "needs_reemission": needs_reemission,
                "same_head_reemit": {
                    "kind": kind,
                    "head_sha": head_sha,
                    "parent_url": parent_url,
                },
            }
        )
        + "\n",
        encoding="utf-8",
    )


def test_reemit_comment_body_includes_markers_and_parent_link() -> None:
    body = reemit_same_head_review.reemit_comment_body(
        kind="findings",
        head_sha="abc1234deadbeef",
        parent_url="https://example.com/parent",
    )
    assert "findings" in body
    assert "[previous Faire Review state](https://example.com/parent)" in body
    assert fetch_pr_metadata.REEMIT_MARKER in body
    assert f"{fetch_pr_metadata.REEMIT_KIND_PREFIX}findings)" in body
    assert approve_pr.reviewed_sha_marker("abc1234deadbeef") in body
    assert approve_pr.BLOCKED_EXTERNAL_MARKER not in body


def test_reemit_comment_body_is_signed_when_secret_set(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    body = reemit_same_head_review.reemit_comment_body(
        kind="findings",
        head_sha="abc1234deadbeef",
        parent_url="https://example.com/parent",
    )
    assert comment_signature.verify_body(body, "test-hmac-secret")
    assert fetch_pr_metadata.REEMIT_MARKER in body


def test_reemit_withhold_body_includes_blocked_external_marker() -> None:
    body = reemit_same_head_review.reemit_comment_body(
        kind="withhold",
        head_sha="abc1234deadbeef",
        parent_url="https://example.com/parent",
    )
    assert "withheld approval" in body
    assert approve_pr.BLOCKED_EXTERNAL_MARKER in body
    assert f"{fetch_pr_metadata.REEMIT_KIND_PREFIX}withhold)" in body


def test_shadow_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=1,
        pr_summary=summary,
        run_mode="shadow",
    )
    assert result == {
        "run_mode": "shadow",
        "kind": "findings",
        "posted": False,
        "skipped": True,
        "action": "noop",
    }
    assert recorded == []


def test_local_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="approval")
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=1,
        pr_summary=summary,
        run_mode="local",
    )
    assert result["action"] == "noop"
    assert result["skipped"] is True
    assert recorded == []


def test_approval_reemit_posts_approve_payload(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    summary = tmp_path / "pr_summary.json"
    head = "abc1234deadbeef"
    _write_summary(summary, kind="approval", head_sha=head)
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=42,
        pr_summary=summary,
        run_mode="production",
        owner="Faire",
    )
    assert result["action"] == "approved"
    assert result["posted"] is True
    assert len(recorded) == 1
    req = recorded[0]
    assert req.get_method() == "POST"
    assert "/repos/Faire/shared-eng/pulls/42/reviews" in req.full_url
    payload = json.loads(req.data.decode("utf-8"))
    assert payload == {
        "commit_id": head,
        "event": "APPROVE",
        "body": approve_pr.APPROVAL_BODY,
    }


def test_approval_soft_422_posts_marker_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    summary = tmp_path / "pr_summary.json"
    head = "abc1234deadbeef"
    _write_summary(summary, kind="approval", head_sha=head)
    err = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/shared-eng/pulls/42/reviews",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"already approved"}'),
    )
    recorded = _install_recorder(
        monkeypatch,
        responses={
            ("POST", "/pulls/42/reviews"): err,
            ("POST", "/issues/42/comments"): FakeResponse(201, {"id": 99}),
        },
    )
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=42,
        pr_summary=summary,
        run_mode="production",
        owner="Faire",
    )
    assert result["action"] == "comment_posted"
    assert result["posted"] is True
    assert len(recorded) == 2
    comment_req = recorded[1]
    assert "/issues/42/comments" in comment_req.full_url
    body = json.loads(comment_req.data.decode("utf-8"))["body"]
    assert fetch_pr_metadata.REEMIT_MARKER in body
    assert f"{fetch_pr_metadata.REEMIT_KIND_PREFIX}approval)" in body
    assert approve_pr.reviewed_sha_marker(head) in body


def test_findings_reemit_posts_linked_issue_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    summary = tmp_path / "pr_summary.json"
    parent = "https://github.com/Faire/shared-eng/pull/42#pullrequestreview-7"
    _write_summary(summary, kind="findings", parent_url=parent)
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=42,
        pr_summary=summary,
        run_mode="swarm",
        owner="Faire",
    )
    assert result == {
        "run_mode": "swarm",
        "kind": "findings",
        "posted": True,
        "skipped": False,
        "action": "comment_posted",
    }
    assert len(recorded) == 1
    req = recorded[0]
    assert req.get_method() == "POST"
    assert "/repos/Faire/shared-eng/issues/42/comments" in req.full_url
    body = json.loads(req.data.decode("utf-8"))["body"]
    assert f"[previous Faire Review state]({parent})" in body
    assert "findings" in body
    assert fetch_pr_metadata.REEMIT_MARKER in body


def test_withhold_reemit_posts_linked_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    summary = tmp_path / "pr_summary.json"
    parent = "https://github.com/Faire/shared-eng/pull/42#issuecomment-8"
    _write_summary(summary, kind="withhold", parent_url=parent)
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    result = reemit_same_head_review.run(
        repo="shared-eng",
        pr_number=42,
        pr_summary=summary,
        run_mode="production",
        owner="Faire",
    )
    assert result["action"] == "comment_posted"
    body = json.loads(recorded[0].data.decode("utf-8"))["body"]
    assert "withheld approval" in body
    assert approve_pr.BLOCKED_EXTERNAL_MARKER in body
    assert f"[previous Faire Review state]({parent})" in body


def test_findings_comment_422_is_hard_failure_not_posted(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Issue-comment 422 did not write trusted state — must not report success."""
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    err = urllib.error.HTTPError(
        url="https://api.github.com/x",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"nope"}'),
    )
    _install_recorder(monkeypatch, responses={("POST", "/issues/42/comments"): err})
    monkeypatch.setenv("GH_TOKEN", "token")

    with pytest.raises(RuntimeError, match="HTTP 422"):
        reemit_same_head_review.run(
            repo="shared-eng",
            pr_number=42,
            pr_summary=summary,
            run_mode="production",
            owner="Faire",
        )


def test_findings_comment_422_main_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    err = urllib.error.HTTPError(
        url="https://api.github.com/x",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"nope"}'),
    )
    _install_recorder(monkeypatch, responses={("POST", "/issues/42/comments"): err})
    monkeypatch.setenv("GH_TOKEN", "token")

    code = reemit_same_head_review.main(
        [
            "--repo",
            "shared-eng",
            "--pr-number",
            "42",
            "--pr-summary",
            str(summary),
            "--run-mode",
            "production",
            "--owner",
            "Faire",
        ]
    )
    assert code == 1
    # Must not print a success summary with posted=true.
    out = capsys.readouterr().out.strip()
    assert out == ""


def test_approval_422_then_marker_comment_422_is_hard_failure(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """APPROVE soft-422 fallback only counts when the marker comment lands."""
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="approval")
    approve_err = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/shared-eng/pulls/42/reviews",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"already approved"}'),
    )
    comment_err = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/shared-eng/issues/42/comments",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"invalid"}'),
    )
    _install_recorder(
        monkeypatch,
        responses={
            ("POST", "/pulls/42/reviews"): approve_err,
            ("POST", "/issues/42/comments"): comment_err,
        },
    )
    monkeypatch.setenv("GH_TOKEN", "token")

    with pytest.raises(RuntimeError, match="HTTP 422"):
        reemit_same_head_review.run(
            repo="shared-eng",
            pr_number=42,
            pr_summary=summary,
            run_mode="production",
            owner="Faire",
        )


def test_rejects_missing_flags(tmp_path: Path) -> None:
    path = tmp_path / "pr_summary.json"
    path.write_text(
        json.dumps(
            {
                "head_sha": "abc",
                "already_reviewed": False,
                "needs_reemission": True,
                "same_head_reemit": {
                    "kind": "findings",
                    "head_sha": "abc",
                    "parent_url": None,
                },
            }
        ),
        encoding="utf-8",
    )
    with pytest.raises(ValueError, match="already_reviewed"):
        reemit_same_head_review.run(
            repo="shared-eng",
            pr_number=1,
            pr_summary=path,
            run_mode="production",
        )


def test_positive_int_accepts_integer_and_whole_float_string() -> None:
    """Profile `pr_number` is `type: number`; runner may render `"30561.0"`."""
    assert reemit_same_head_review._positive_int("30561") == 30561
    assert reemit_same_head_review._positive_int("30561.0") == 30561


def test_positive_int_rejects_non_integral_and_invalid() -> None:
    import argparse

    for bad in ("30561.5", "0", "0.0", "-1", "-3.0", "abc", ""):
        with pytest.raises(argparse.ArgumentTypeError):
            reemit_same_head_review._positive_int(bad)


def test_main_accepts_whole_float_pr_number(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    recorded = _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    code = reemit_same_head_review.main(
        [
            "--repo",
            "shared-eng",
            "--pr-number",
            "30561.0",
            "--pr-summary",
            str(summary),
            "--run-mode",
            "production",
            "--owner",
            "Faire",
        ]
    )
    assert code == 0
    assert "/issues/30561/comments" in recorded[0].full_url
    assert json.loads(capsys.readouterr().out)["posted"] is True


def test_main_rejects_non_whole_pr_number(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    monkeypatch.setenv("GH_TOKEN", "token")

    with pytest.raises(SystemExit) as exc:
        reemit_same_head_review.main(
            [
                "--repo",
                "shared-eng",
                "--pr-number",
                "30561.5",
                "--pr-summary",
                str(summary),
                "--run-mode",
                "production",
            ]
        )
    assert exc.value.code == 2


def test_main_production_success(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, kind="findings")
    _install_recorder(monkeypatch)
    monkeypatch.setenv("GH_TOKEN", "token")

    code = reemit_same_head_review.main(
        [
            "--repo",
            "shared-eng",
            "--pr-number",
            "42",
            "--pr-summary",
            str(summary),
            "--run-mode",
            "production",
            "--owner",
            "Faire",
        ]
    )
    assert code == 0
    out = json.loads(capsys.readouterr().out)
    assert out["action"] == "comment_posted"
    assert out["posted"] is True
