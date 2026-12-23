"""Tests for post_summary_comments.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import comment_signature
import post_summary_comments
import pytest
import summaries_artifact

HEAD_SHA = "abcdef1234567890"
SKILL = "data-pr-review"
PR_URL = "https://github.com/Faire/datascience/pull/69554"
POSTED_URL = f"{PR_URL}#issuecomment-4242"


class FakeResponse:
    """Mimics urlopen() context manager — has .status and .read()."""

    def __init__(self, status: int = 200, payload: Any = None) -> None:
        self.status = status
        self._payload = payload if payload is not None else {"id": 4242}

    def __enter__(self) -> "FakeResponse":
        return self

    def __exit__(self, *_args: object) -> None:
        return None

    def read(self) -> bytes:
        if isinstance(self._payload, bytes):
            return self._payload
        return json.dumps(self._payload).encode("utf-8")


def _install_recorder(
    monkeypatch: pytest.MonkeyPatch,
    *,
    issue_comments: list[dict[str, Any]] | None = None,
    errors: dict[str, urllib.error.HTTPError] | None = None,
    write_payload: dict[str, Any] | bytes | None = None,
) -> list[urllib.request.Request]:
    """Stub urlopen: GET lists `issue_comments`; `errors` maps a method to the
    HTTPError its first call raises. POST answers comment 4242 and PATCH the
    comment it targets, as GitHub does, unless `write_payload` is given."""
    requests: list[urllib.request.Request] = []
    pending = dict(errors or {})

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        assert timeout == post_summary_comments.HTTP_TIMEOUT_SECONDS
        requests.append(request)
        method = request.get_method()
        if method in pending:
            raise pending.pop(method)
        if method == "GET":
            return FakeResponse(payload=issue_comments or [])
        if write_payload is not None:
            payload = write_payload
        else:
            comment_id = 4242 if method == "POST" else request.full_url.split("/")[-1]
            payload = {
                "id": comment_id,
                "html_url": f"{PR_URL}#issuecomment-{comment_id}",
            }
        return FakeResponse(status=201 if method == "POST" else 200, payload=payload)

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    return requests


def _http_error(code: int) -> urllib.error.HTTPError:
    return urllib.error.HTTPError(
        url="https://api.github.com/x",
        code=code,
        msg="error",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"nope"}'),
    )


def _run(argv: list[str]) -> tuple[int, dict[str, Any]]:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_summary_comments.main(argv)
    return code, json.loads(stdout.getvalue() or "{}")


def _common_args(
    tmp_path: Path,
    *,
    summaries: list[dict[str, str]] | None,
    run_mode: str = "production",
    skills: list[dict[str, Any]] | None = None,
) -> list[str]:
    summaries_path = tmp_path / "summaries" / "summaries.json"
    if summaries is not None:
        summaries_path.parent.mkdir(parents=True, exist_ok=True)
        summaries_path.write_text(json.dumps({"summaries": summaries}), "utf-8")
    pr_summary = tmp_path / "pr_summary.json"
    pr_summary.write_text(json.dumps({"head_sha": HEAD_SHA}), "utf-8")
    args = [
        "--summaries",
        str(summaries_path),
        "--pr-summary",
        str(pr_summary),
        "--repo",
        "datascience",
        "--pr-number",
        "69554",
        "--run-mode",
        run_mode,
    ]
    if skills is not None:
        skills_path = tmp_path / "selected_skills_with_review_sets.json"
        skills_path.write_text(json.dumps({"merged_skills": skills}), "utf-8")
        args.extend(["--skills-path", str(skills_path)])
    return args


def _existing(
    summary: str,
    *,
    id: int = 555,
    login: str = "faire-review[bot]",
    sha: str = "0123456789abcdef",
) -> dict[str, Any]:
    return {
        "id": id,
        "html_url": f"{PR_URL}#issuecomment-{id}",
        "body": summaries_artifact.plan_summary_comment(
            [], skill_id=SKILL, summary=summary, head_sha=sha
        ).body,
        "user": {"login": login},
        "updated_at": "2026-10-06T06:37:22Z",
    }


def _marker(skill_id: str) -> str:
    return f"{summaries_artifact.SUMMARY_MARKER_PREFIX}{skill_id})"


def _writes(requests: list[urllib.request.Request]) -> list[urllib.request.Request]:
    return [r for r in requests if r.get_method() != "GET"]


def _body(request: urllib.request.Request) -> str:
    return json.loads(request.data.decode("utf-8"))["body"]  # type: ignore[union-attr]


# ----- mode gating ----------------------------------------------------------


@pytest.mark.parametrize("run_mode", ["shadow", "local"])
def test_non_posting_modes_are_noops(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, run_mode: str
) -> None:
    requests = _install_recorder(monkeypatch)

    code, out = _run(
        _common_args(
            tmp_path, summaries=[{"skill_id": SKILL, "summary": "x"}], run_mode=run_mode
        )
    )

    assert code == 0
    assert out == {
        "run_mode": run_mode,
        "posted": 0,
        "updated": 0,
        "unchanged": 0,
        "skipped": True,
        "comments": [],
    }
    assert requests == []


def test_missing_summaries_file_is_a_noop(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """collect_summaries can be skipped; no file means nothing to post."""
    requests = _install_recorder(monkeypatch)

    code, out = _run(_common_args(tmp_path, summaries=None))

    assert code == 0
    assert out["skipped"] is True
    assert out["comments"] == []
    assert requests == []


def test_hidden_only_summaries_are_skipped(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A search-marker summary has nothing to show; the review body carries it
    (post_github_comments / approve_pr), so it must not add a comment here."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, out = _run(
        _common_args(
            tmp_path,
            summaries=[
                {
                    "skill_id": "agentic-testing-check-android",
                    "summary": "[//]: # (agentic-testing-candidate v8: no test)",
                }
            ],
        )
    )

    assert code == 0
    assert out["skipped"] is True
    assert requests == []


def test_hidden_skill_posts_no_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A skill with `hidden: true` never gets a summary comment, even
    when its summary has visible text."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, out = _run(
        _common_args(
            tmp_path,
            summaries=[{"skill_id": SKILL, "summary": "## Review Summary"}],
            skills=[{"id": SKILL, "product_area": "AI_TOOLS", "hidden": True}],
        )
    )

    assert code == 0
    assert out["skipped"] is True
    assert requests == []


# ----- upsert -----------------------------------------------------------------


def test_first_summary_posts_a_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, out = _run(
        _common_args(
            tmp_path,
            summaries=[{"skill_id": SKILL, "summary": "## Review Summary"}],
            run_mode="swarm",
            skills=[{"id": SKILL, "product_area": "AI_TOOLS"}],
        )
    )

    assert code == 0
    assert out == {
        "run_mode": "swarm",
        "posted": 1,
        "updated": 0,
        "unchanged": 0,
        "skipped": False,
        "comments": [
            {"skill_id": SKILL, "comment_url": POSTED_URL, "action": "posted"}
        ],
    }
    [post] = _writes(requests)
    assert post.get_method() == "POST"
    assert post.full_url.endswith("/repos/Faire/datascience/issues/69554/comments")
    body = _body(post)
    assert body.startswith("## Review Summary\n")
    assert _marker(SKILL) in body
    assert "owned by the `AI_TOOLS` pod" in body


def test_changed_summary_edits_the_existing_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch, issue_comments=[_existing("1. old")])

    code, out = _run(
        _common_args(
            tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. old\n2. new"}]
        )
    )

    assert code == 0
    assert out["updated"] == 1 and out["posted"] == 0
    assert out["comments"] == [
        {
            "skill_id": SKILL,
            "comment_url": f"{PR_URL}#issuecomment-555",
            "action": "updated",
        }
    ]
    [patch] = _writes(requests)
    assert patch.get_method() == "PATCH"
    assert patch.full_url.endswith("/repos/Faire/datascience/issues/comments/555")
    body = _body(patch)
    assert body.startswith("1. old\n2. new\n")
    assert "`abcdef123456`" in body


def test_same_summary_on_a_new_commit_leaves_the_comment_untouched(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The footer names a SHA, but only a change in the summary text edits the
    comment, so an unchanged summary never churns it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch, issue_comments=[_existing("1. same")])

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. same\n"}])
    )

    assert code == 0
    assert out["unchanged"] == 1
    assert out["comments"] == [
        {
            "skill_id": SKILL,
            "comment_url": f"{PR_URL}#issuecomment-555",
            "action": "unchanged",
        }
    ]
    assert _writes(requests) == []


def test_untrusted_existing_comment_is_rewritten_even_with_same_text(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Once the HMAC secret is set, an unsigned comment is re-signed so the next
    round can trust it as its prior summary."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    existing = _existing("1. same")  # rendered with no secret set: unsigned
    monkeypatch.setenv(comment_signature.SECRET_ENV, "s3cret")
    requests = _install_recorder(monkeypatch, issue_comments=[existing])

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. same"}])
    )

    assert code == 0
    assert out["updated"] == 1
    [patch] = _writes(requests)
    assert comment_signature.verify_body(_body(patch), "s3cret")


def test_comment_by_another_author_is_never_edited(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(
        monkeypatch, issue_comments=[_existing("1. old", login="mallory")]
    )

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. new"}])
    )

    assert code == 0
    assert out["posted"] == 1
    [post] = _writes(requests)
    assert post.get_method() == "POST"


def test_each_skill_gets_its_own_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch, issue_comments=[_existing("1. same")])

    code, out = _run(
        _common_args(
            tmp_path,
            summaries=[
                {"skill_id": SKILL, "summary": "1. same"},
                {"skill_id": "test-coverage-check", "summary": "Coverage ok."},
            ],
        )
    )

    assert code == 0
    assert (out["posted"], out["updated"], out["unchanged"]) == (1, 0, 1)
    assert out["comments"] == [
        {
            "skill_id": SKILL,
            "comment_url": f"{PR_URL}#issuecomment-555",
            "action": "unchanged",
        },
        {
            "skill_id": "test-coverage-check",
            "comment_url": POSTED_URL,
            "action": "posted",
        },
    ]
    [post] = _writes(requests)
    assert _marker("test-coverage-check") in _body(post)


def test_deleted_comment_on_patch_falls_back_to_post(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(
        monkeypatch,
        issue_comments=[_existing("1. old")],
        errors={"PATCH": _http_error(404)},
    )

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. new"}])
    )

    assert code == 0
    assert out["posted"] == 1
    assert out["comments"] == [
        {"skill_id": SKILL, "comment_url": POSTED_URL, "action": "posted"}
    ]
    patch, post = _writes(requests)
    assert (patch.get_method(), post.get_method()) == ("PATCH", "POST")
    assert _body(post) == _body(patch)


def test_422_is_a_soft_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch, errors={"POST": _http_error(422)})

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "x"}])
    )

    assert code == 0
    assert (out["posted"], out["updated"], out["unchanged"]) == (0, 0, 0)
    assert out["comments"] == []


def test_response_without_html_url_omits_comment_url(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch, write_payload={"id": 4242})

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "x"}])
    )

    assert code == 0
    assert out["comments"] == [{"skill_id": SKILL, "action": "posted"}]


def test_patch_422_is_a_soft_noop(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(
        monkeypatch,
        issue_comments=[_existing("1. old")],
        errors={"PATCH": _http_error(422)},
    )

    code, out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "1. new"}])
    )

    assert code == 0
    assert (out["posted"], out["updated"], out["unchanged"]) == (0, 0, 0)
    assert out["comments"] == []


def test_unreadable_write_response_does_not_stop_later_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The write succeeded, so a body that is neither UTF-8 nor JSON only
    loses that comment's URL."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    other = "test-coverage-check"
    requests = _install_recorder(monkeypatch, write_payload=b"\xff\xfe{")

    code, out = _run(
        _common_args(
            tmp_path,
            summaries=[
                {"skill_id": SKILL, "summary": "x"},
                {"skill_id": other, "summary": "Coverage ok."},
            ],
        )
    )

    assert code == 0
    assert out["comments"] == [
        {"skill_id": SKILL, "action": "posted"},
        {"skill_id": other, "action": "posted"},
    ]
    assert len(_writes(requests)) == 2


def test_other_http_errors_exit_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch, errors={"POST": _http_error(500)})

    code, _out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "x"}])
    )

    assert code == 1


def test_missing_token_exits_1(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("GH_TOKEN", raising=False)
    _install_recorder(monkeypatch)

    code, _out = _run(
        _common_args(tmp_path, summaries=[{"skill_id": SKILL, "summary": "x"}])
    )

    assert code == 1
