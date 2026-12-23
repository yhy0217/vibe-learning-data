"""Tests for approve_pr.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import approve_pr
import comment_signature
import pytest


def _write_findings(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n", encoding="utf-8"
    )


def _write_unresolved_comments(path: Path, comments: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"comments": comments}, indent=2) + "\n", encoding="utf-8"
    )


def _write_pr_comments(
    path: Path,
    *,
    review_comments: list[dict[str, Any]] | None = None,
    issue_comments: list[dict[str, Any]] | None = None,
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(
            {
                "review_comments": (
                    review_comments if review_comments is not None else []
                ),
                "issue_comments": issue_comments if issue_comments is not None else [],
            },
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )


def _write_pr_summary(path: Path, head_sha: str, pr_author: str | None = None) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload: dict[str, Any] = {"head_sha": head_sha}
    if pr_author is not None:
        payload["author"] = pr_author
    path.write_text(json.dumps(payload) + "\n", encoding="utf-8")


def _write_summaries(path: Path, summaries: list[dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"summaries": summaries}) + "\n", encoding="utf-8")


def _finding(*, id: str) -> dict[str, Any]:
    return {
        "id": id,
        "skill_id": "review-logic-correctness",
        "file_path": "src/app.py",
        "line_range": [12, 14],
        "description": "Guard against None before dereferencing.",
        "confidence": 0.9,
        "severity": 0.7,
    }


def _bot_approval(
    *,
    review_id: int = 9001,
    commit_id: str = "abcdef1234567890",
    login: str = "faire-review[bot]",
    state: str = "APPROVED",
    submitted_at: str = "2026-06-05T00:00:00Z",
) -> dict[str, Any]:
    return {
        "id": review_id,
        "user": {"login": login},
        "state": state,
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": commit_id,
        "submitted_at": submitted_at,
    }


def _comment(
    *,
    comment_id: int = 100,
    comment_type: str = "review",
    url: str = "https://github.com/Faire/backend/pull/259193#discussion_r100",
    path: str | None = "src/app.py",
    line: int | None = 12,
    author: str = "alice",
    reason: str = "Guard against None before dereferencing.",
) -> dict[str, Any]:
    return {
        "comment_id": comment_id,
        "comment_type": comment_type,
        "url": url,
        "path": path,
        "line": line,
        "author": author,
        "reason": reason,
    }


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
        return json.dumps(self._payload).encode("utf-8")


def _install_recorder(
    monkeypatch: pytest.MonkeyPatch,
    *,
    responses: (
        dict[tuple[str, str], FakeResponse | urllib.error.HTTPError] | None
    ) = None,
) -> list[urllib.request.Request]:
    """Stub urlopen to record calls and return canned responses.

    Canned responses are keyed by ``(method, url_substring)`` because the GET
    list and the POST create share a path (e.g. both reviews calls hit
    ``/pulls/<n>/reviews``; both issue-comment calls hit
    ``/issues/<n>/comments``). Unmatched requests fall back to a method-aware
    default: GET returns an empty JSON array (list endpoints), everything else
    returns ``{"id": ...}`` (a created/updated resource).
    """
    requests: list[urllib.request.Request] = []
    canned = responses or {}

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        assert timeout == approve_pr.HTTP_TIMEOUT_SECONDS
        requests.append(request)
        url = request.full_url
        method = request.get_method()
        key = next(
            (k for k in canned if k[0] == method and k[1] in url),
            None,
        )
        if key is None:
            return FakeResponse(payload=[] if method == "GET" else {"id": 4242})
        result = canned[key]
        if isinstance(result, urllib.error.HTTPError):
            raise result
        return result

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    return requests


def _run(argv: list[str]) -> tuple[int, dict[str, Any]]:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = approve_pr.main(argv)
    return code, json.loads(stdout.getvalue() or "{}")


def _common_args(
    tmp_path: Path,
    *,
    findings: list[dict[str, Any]] | None = None,
    unresolved_comments: list[dict[str, Any]] | None = None,
    pr_comments: dict[str, Any] | None = None,
    head_sha: str = "abcdef1234567890",
    pr_author: str | None = None,
    run_mode: str = "production",
    summaries: list[dict[str, str]] | None = None,
    skills: list[dict[str, Any]] | None = None,
) -> list[str]:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    unresolved = tmp_path / "comments" / "unresolved_comments.json"
    comments = tmp_path / "pr_comments.json"
    pr_summary = tmp_path / "pr_summary.json"
    _write_findings(surviving, findings if findings is not None else [])
    _write_unresolved_comments(
        unresolved, unresolved_comments if unresolved_comments is not None else []
    )
    if pr_comments is None:
        _write_pr_comments(comments)
    else:
        comments.parent.mkdir(parents=True, exist_ok=True)
        comments.write_text(json.dumps(pr_comments, indent=2) + "\n", encoding="utf-8")
    _write_pr_summary(pr_summary, head_sha, pr_author)
    args = [
        "--surviving-findings",
        str(surviving),
        "--unresolved-comments",
        str(unresolved),
        "--pr-comments",
        str(comments),
        "--pr-summary",
        str(pr_summary),
        "--repo",
        "backend",
        "--pr-number",
        "259193",
        "--run-mode",
        run_mode,
    ]
    if summaries is not None:
        summaries_path = tmp_path / "summaries" / "summaries.json"
        _write_summaries(summaries_path, summaries)
        args.extend(["--summaries", str(summaries_path)])
    if skills is not None:
        skills_path = tmp_path / "selected_skills_with_review_sets.json"
        skills_path.write_text(
            json.dumps({"merged_skills": skills}) + "\n", encoding="utf-8"
        )
        args.extend(["--skills-path", str(skills_path)])
    return args


# ----- mode gating ----------------------------------------------------------


def test_shadow_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, run_mode="shadow"))

    assert code == 0
    assert requests == []
    assert summary == {
        "run_mode": "shadow",
        "approved": False,
        "skipped": True,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


def test_local_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, run_mode="local"))

    assert code == 0
    assert requests == []
    assert summary["skipped"] is True
    assert summary["approved"] is False


def test_swarm_mode_approves_on_empty_findings(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, findings=[], run_mode="swarm"))

    assert code == 0
    # A GET to look for a live approval at this head, then the POST.
    assert [r.get_method() for r in requests] == ["GET", "POST"]
    assert requests[-1].full_url.endswith("/repos/Faire/backend/pulls/259193/reviews")
    assert summary == {
        "run_mode": "swarm",
        "approved": True,
        "skipped": False,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


def test_swarm_mode_skips_on_surviving_findings(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    findings = [_finding(id="55555555-5555-4555-8555-555555555555")]

    code, summary = _run(_common_args(tmp_path, findings=findings, run_mode="swarm"))

    assert code == 0
    # Look for a live approval to dismiss; nothing live → GET only.
    assert [r.get_method() for r in requests] == ["GET"]
    assert summary == {
        "run_mode": "swarm",
        "approved": False,
        "skipped": True,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


# ----- empty findings: the approve path -------------------------------------


def test_empty_findings_submits_approve_review(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET", "POST"]
    review_req = requests[-1]
    assert review_req.full_url.endswith("/repos/Faire/backend/pulls/259193/reviews")
    assert review_req.method == "POST"
    body = json.loads(review_req.data.decode("utf-8"))  # type: ignore[union-attr]
    assert body["commit_id"] == "abcdef1234567890"
    assert body["event"] == "APPROVE"
    assert isinstance(body["body"], str) and body["body"]
    assert summary == {
        "run_mode": "production",
        "approved": True,
        "skipped": False,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


def test_empty_findings_approve_folds_in_skill_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREL-423: on a clean diff, approve_pr — not the removed
    post_github_summaries.py — is the only thing that speaks to the PR, so any
    hidden-only skill `summary` strings fold into the APPROVE review's body."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            skills=[
                {"id": "agentic-testing-check-android", "product_area": "AI_TOOLS"}
            ],
            summaries=[
                {
                    "skill_id": "agentic-testing-check-android",
                    "summary": "[//]: # (agentic-testing-candidate v8: no test pins the new branch)",
                }
            ],
        )
    )

    assert code == 0
    review_req = requests[-1]
    body = json.loads(review_req.data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert body.startswith(approve_pr.APPROVAL_BODY)
    assert "[//]: # (agentic-testing-candidate v8: no test pins the new branch)" in body
    assert "owned by the `AI_TOOLS` pod" in body
    assert approve_pr.is_approval_review_body(body)


def test_empty_findings_approve_for_hidden_skill_shows_only_the_approval_line(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A `hidden` skill emits plain text; the approval body wraps it as a hidden
    marker and adds no separator or skill attribution."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            skills=[
                {
                    "id": "agentic-testing-check-frontend",
                    "product_area": "AI_TOOLS",
                    "hidden": True,
                }
            ],
            summaries=[
                {
                    "skill_id": "agentic-testing-check-frontend",
                    "summary": "agentic-testing-candidate v8: no test pins the new branch",
                }
            ],
        )
    )

    assert code == 0
    body = json.loads(requests[-1].data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert body == (
        approve_pr.APPROVAL_BODY
        + "\n\n[//]: # (agentic-testing-candidate v8: no test pins the new branch)"
    )
    assert approve_pr.is_approval_review_body(body)


def test_approval_body_leaves_out_visible_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Visible summaries live in each skill's own summary comment
    (post_summary_comments.py), edited in place, not in every round's review."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            summaries=[{"skill_id": "data-pr-review-peer", "summary": "## Review"}],
        )
    )

    assert code == 0
    body = json.loads(requests[-1].data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert body == approve_pr.APPROVAL_BODY


def test_approval_review_body_prefix_matches_with_folded_summaries() -> None:
    """`is_approval_review_body` must recognize a body carrying a summaries
    section, not just the exact fixed string (CREL-423)."""
    from summaries_artifact import render_summaries_block

    block = render_summaries_block(
        [{"skill_id": "some-skill", "summary": "All good here."}]
    )
    body = approve_pr.APPROVAL_BODY + block

    assert approve_pr.is_approval_review_body(body)
    assert not approve_pr.is_approval_review_body(
        "🤖 *Faire Review (AI) — see inline findings below.*"
    )
    assert not approve_pr.is_approval_review_body("random text")


def test_withheld_approval_folds_in_skill_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREL-423: when approval is withheld for unresolved existing comments,
    the withhold comment is the only PR-visible artifact this run posts, so
    hidden-only skill summaries must land there rather than being dropped."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=[_comment()],
            summaries=[
                {
                    "skill_id": "some-skill",
                    "summary": "[//]: # (test-coverage-quality v4 unit=sufficient: covered)",
                }
            ],
        )
    )

    assert code == 0
    post_req = next(r for r in requests if r.get_method() == "POST")
    body = json.loads(post_req.data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert "[//]: # (test-coverage-quality v4 unit=sufficient: covered)" in body
    assert "`some-skill`" in body


def test_live_approval_at_head_is_not_reposted(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """This step runs on same-head requests too. GitHub records a repeat
    APPROVE from the same reviewer as another review event, so a duplicate
    build under an unchanged PR would grow the timeline without moving
    merge-readiness. The live approval at this head is already the decision
    this run reaches, so leave it standing."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    approval = {
        "id": 9101,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET"]
    assert summary["already_approved"] is True
    assert summary["approved"] is False
    assert summary["skipped"] is True


def test_approval_on_an_older_head_does_not_suppress_a_new_one(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The short-circuit is scoped to the exact head SHA. An approval left on
    an earlier commit says nothing about this one, so the new head still gets
    its own APPROVE."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    approval = {
        "id": 9102,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "0000000000old",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET", "POST"]
    assert summary["already_approved"] is False
    assert summary["approved"] is True


def test_owner_override_via_env(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv("GITHUB_REPOSITORY_OWNER", "AcmeOrg")
    requests = _install_recorder(monkeypatch)

    code, _ = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert requests[-1].full_url.endswith("/repos/AcmeOrg/backend/pulls/259193/reviews")


# ----- non-empty findings: post_github_comments owns this case --------------


def test_findings_present_skips_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    findings = [_finding(id="11111111-1111-4111-8111-111111111111")]

    code, summary = _run(_common_args(tmp_path, findings=findings))

    assert code == 0
    # Look for a live approval to dismiss; nothing live → GET only.
    assert [r.get_method() for r in requests] == ["GET"]
    assert summary == {
        "run_mode": "production",
        "approved": False,
        "skipped": True,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


def test_findings_dismiss_previous_approval_on_older_commit(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A COMMENT review on a new commit does not replace GitHub's prior
    APPROVE. Faire Review must dismiss the stale approval so the PR is not
    mergeable while outstanding findings sit on the latest head."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    findings = [_finding(id="11111111-1111-4111-8111-111111111111")]
    approval = _bot_approval(review_id=9007, commit_id="0000000000old")
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=findings,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    assert puts[0].full_url.endswith(
        "/repos/Faire/backend/pulls/259193/reviews/9007/dismissals"
    )
    message = json.loads(puts[0].data.decode("utf-8"))["message"]  # type: ignore[union-attr]
    assert "abcdef123456" in message
    assert "finding" in message
    assert not any(
        r.get_method() == "POST" and r.full_url.rstrip("/").endswith("/reviews")
        for r in requests
    )
    assert summary["skipped"] is True
    assert summary["approved"] is False
    assert summary["dismissed_approval"] is True


def test_failed_skills_withhold_approval_and_dismiss_previous_one(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """perform_reviews uses on_error: continue, so a skill that failed or timed
    out leaves an empty findings list. That review is incomplete: it must not
    approve, and an earlier approval must not stand."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    approval = _bot_approval(review_id=9007, commit_id="0000000000old")
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run([*_common_args(tmp_path, findings=[]), "--failed-skills", "2"])

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    message = json.loads(puts[0].data.decode("utf-8"))["message"]  # type: ignore[union-attr]
    assert "2 review skill(s) did not finish" in message
    assert not any(
        r.get_method() == "POST" and r.full_url.rstrip("/").endswith("/reviews")
        for r in requests
    )
    assert summary["approved"] is False
    assert summary["skipped"] is True
    assert summary["dismissed_approval"] is True


def test_zero_failed_skills_still_approves(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run([*_common_args(tmp_path, findings=[]), "--failed-skills", "0"])

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET", "POST"]
    assert summary["approved"] is True


def test_findings_dismisses_all_live_self_approvals(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """If stale-review-dismiss is off, more than one APPROVE can still be
    live. Leaving any of them standing would keep the reviewer approved."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    findings = [_finding(id="11111111-1111-4111-8111-111111111111")]
    older = _bot_approval(review_id=9008, commit_id="aaa111")
    newer = _bot_approval(review_id=9009, commit_id="bbb222")
    requests = _install_recorder(
        monkeypatch,
        responses={
            ("GET", "/pulls/259193/reviews"): FakeResponse(payload=[older, newer])
        },
    )

    code, summary = _run(_common_args(tmp_path, findings=findings))

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    put_urls = sorted(r.full_url for r in puts)
    assert put_urls == [
        "https://api.github.com/repos/Faire/backend/pulls/259193/reviews/9008/dismissals",
        "https://api.github.com/repos/Faire/backend/pulls/259193/reviews/9009/dismissals",
    ]
    assert summary["dismissed_approval"] is True


# ----- unresolved existing comments: withhold + explain ---------------------


def test_unresolved_comment_posts_blocked_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Empty surviving findings but an unresolved existing comment must
    withhold the APPROVE review and post a fresh "address existing comments"
    comment naming the reviewed head SHA and linking the blocking comment."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    unresolved = [_comment(comment_id=100, reason="Guard against None.")]

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    # GET reviews, POST the new comment. No APPROVE review.
    methods = [(r.get_method(), r.full_url) for r in requests]
    assert any(m == "GET" and "/pulls/259193/reviews" in u for m, u in methods)
    posts = [r for r in requests if r.get_method() == "POST"]
    assert len(posts) == 1
    post = posts[0]
    assert post.full_url.endswith("/repos/Faire/backend/issues/259193/comments")
    text = json.loads(post.data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert "abcdef123456" in text  # short head SHA (12 chars)
    assert approve_pr.BLOCKED_EXTERNAL_MARKER in text
    assert "existing review comments" in text
    # The blocking comment is rendered as a link with its reason.
    assert (
        "[src/app.py:12](https://github.com/Faire/backend/pull/259193#discussion_r100)"
        in text
    )
    assert "Guard against None." in text
    # No APPROVE review was submitted (no POST to the reviews endpoint).
    assert not any(
        r.get_method() == "POST" and "/pulls/259193/reviews" in r.full_url
        for r in requests
    )
    assert summary == {
        "run_mode": "production",
        "approved": False,
        "skipped": True,
        "already_approved": False,
        "blocked_external_unresolved": True,
        "blocked_comment_action": "posted",
        "dismissed_approval": False,
    }


def test_unresolved_comment_missing_token_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The withhold branch needs the token to post a comment."""
    monkeypatch.delenv("GH_TOKEN", raising=False)
    requests = _install_recorder(monkeypatch)
    unresolved = [_comment()]

    code, _ = _run(_common_args(tmp_path, findings=[], unresolved_comments=unresolved))

    assert code == 1
    assert requests == []


@pytest.mark.parametrize("existing_sha", ["abcdef1234567890", "0000000000old"])
def test_unresolved_comment_posts_new_comment_instead_of_editing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, existing_sha: str
) -> None:
    """An earlier blocked comment, for the same or a different SHA, is never
    edited: every withholding run posts its own new comment."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    existing = {
        "id": 555,
        "body": approve_pr._blocked_external_body(existing_sha, unresolved),
        "updated_at": "2026-06-01T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={
            ("GET", "/issues/259193/comments"): FakeResponse(payload=[existing])
        },
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    assert [r for r in requests if r.get_method() == "PATCH"] == []
    posts = [r for r in requests if r.get_method() == "POST"]
    assert len(posts) == 1
    assert posts[0].full_url.endswith("/repos/Faire/backend/issues/259193/comments")
    assert summary["blocked_comment_action"] == "posted"


def test_unresolved_comment_dismisses_live_approval_at_head(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A same-head re-request that now withholds must withdraw faire-review's
    own still-live APPROVE review — an issue comment alone doesn't touch
    GitHub's merge-readiness state."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = {
        "id": 9001,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    assert puts[0].full_url.endswith(
        "/repos/Faire/backend/pulls/259193/reviews/9001/dismissals"
    )
    message = json.loads(puts[0].data.decode("utf-8"))["message"]  # type: ignore[union-attr]
    assert "abcdef123456" in message
    assert summary["dismissed_approval"] is True


def test_human_approval_with_spoofed_body_is_not_dismissed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """`APPROVAL_BODY` is a public string documented in this repo — a human
    author who happens to post the identical text must not have their own,
    unrelated approval treated as faire-review's and dismissed."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = {
        "id": 9006,
        "user": {"login": "some-human"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    assert [r for r in requests if r.get_method() == "PUT"] == []
    assert summary["dismissed_approval"] is False


def test_other_bot_approval_with_spoofed_body_is_not_dismissed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Another GitHub App that copies `APPROVAL_BODY` must not have its
    approval dismissed — only the Faire Review App identity is in scope."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = {
        "id": 9010,
        "user": {"login": "cursor[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    assert [r for r in requests if r.get_method() == "PUT"] == []
    assert summary["dismissed_approval"] is False


def test_approval_on_older_commit_is_dismissed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """GitHub's review decision is per reviewer, not per commit — an APPROVE
    on an older head still counts toward merge-readiness until dismissed."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = _bot_approval(review_id=9002, commit_id="0000000000old")
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    assert puts[0].full_url.endswith(
        "/repos/Faire/backend/pulls/259193/reviews/9002/dismissals"
    )
    assert summary["dismissed_approval"] is True


def test_already_dismissed_approval_is_not_redismissed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A review already in DISMISSED state is not a live approval to retract."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    dismissed = {
        "id": 9003,
        "user": {"login": "faire-review[bot]"},
        "state": "DISMISSED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[dismissed])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    assert [r for r in requests if r.get_method() == "PUT"] == []
    assert summary["dismissed_approval"] is False


def test_dismiss_404_is_soft_noop(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A 404 on dismissal (e.g. the review vanished between read and write) is
    a benign race, not a build failure."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = {
        "id": 9004,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews/9004/dismissals",
        code=404,
        msg="Not Found",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"Not Found"}'),
    )
    requests = _install_recorder(
        monkeypatch,
        responses={
            ("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval]),
            ("PUT", "/dismissals"): error,
        },
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    assert len([r for r in requests if r.get_method() == "PUT"]) == 1
    assert summary["dismissed_approval"] is False


def test_dismiss_non_benign_failure_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A non-404/422 dismissal failure must not silently claim success."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    unresolved = [_comment()]
    approval = {
        "id": 9005,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews/9005/dismissals",
        code=500,
        msg="Internal Server Error",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b"boom"),
    )
    _install_recorder(
        monkeypatch,
        responses={
            ("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval]),
            ("PUT", "/dismissals"): error,
        },
    )

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 1


def test_missing_unresolved_comments_file_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A missing unresolved-comments artifact is a hard error: the upstream
    stage is a required production dependency."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    pr_summary = tmp_path / "pr_summary.json"
    pr_comments = tmp_path / "pr_comments.json"
    _write_findings(surviving, [])
    _write_pr_summary(pr_summary, "abcdef1234567890")
    _write_pr_comments(pr_comments)

    code, _ = _run(
        [
            "--surviving-findings",
            str(surviving),
            "--unresolved-comments",
            str(tmp_path / "comments" / "does_not_exist.json"),
            "--pr-comments",
            str(pr_comments),
            "--pr-summary",
            str(pr_summary),
            "--repo",
            "backend",
            "--pr-number",
            "259193",
            "--run-mode",
            "production",
        ]
    )

    assert code == 1


def test_resolved_codex_thread_does_not_block_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-133: LLM may still list a resolved Codex thread; approve_pr must
    drop it via pr_comments.is_resolved and approve."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    unresolved = [
        _comment(
            comment_id=74802,
            author="chatgpt-codex-connector[bot]",
            reason="Codex still thinks this is open",
        )
    ]
    pr_comments = {
        "review_comments": [
            {
                "id": 74802,
                "url": "https://github.com/Faire/frontend/pull/74802#discussion_r74802",
                "path": "src/a.ts",
                "line": 10,
                "original_line": 10,
                "body": "Potential bug",
                "author": "chatgpt-codex-connector[bot]",
                "outdated": False,
                "subject_type": "line",
                "is_resolved": True,
                "in_reply_to_id": None,
                "author_thumbs_down": True,
            },
            {
                "id": 74803,
                "url": "https://github.com/Faire/frontend/pull/74802#discussion_r74803",
                "path": "src/a.ts",
                "line": 10,
                "original_line": 10,
                "body": "not concerned",
                "author": "blairmcalpine",
                "outdated": False,
                "subject_type": "line",
                "is_resolved": True,
                "in_reply_to_id": 74802,
                "author_thumbs_down": False,
            },
        ],
        "issue_comments": [],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
        )
    )

    assert code == 0
    assert summary == {
        "run_mode": "production",
        "approved": True,
        "skipped": False,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }
    assert any(r.get_method() == "POST" and "/reviews" in r.full_url for r in requests)


def test_unresolved_codex_still_blocks_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-133: unresolved Codex remains gate-eligible and withholds approval."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    unresolved = [
        _comment(
            comment_id=99,
            author="chatgpt-codex-connector[bot]",
            reason="Still open concern",
        )
    ]
    pr_comments = {
        "review_comments": [
            {
                "id": 99,
                "body": "Potential bug",
                "author": "chatgpt-codex-connector[bot]",
                "is_resolved": False,
                "in_reply_to_id": None,
                "author_thumbs_down": False,
            }
        ],
        "issue_comments": [],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
        )
    )

    assert code == 0
    assert summary["approved"] is False
    assert summary["blocked_external_unresolved"] is True
    assert summary["skipped"] is True


def test_bot_seeded_thumbs_down_alone_does_not_clear_gate(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-133: faire-review's seeded 👎 must not dismiss via author_thumbs_down
    being false; only the staged flag (set from PR-author reactors) counts."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    unresolved = [_comment(comment_id=50, reason="Still open")]
    pr_comments = {
        "review_comments": [
            {
                "id": 50,
                "body": "finding",
                "author": "faire-review[bot]",
                "is_resolved": False,
                "in_reply_to_id": None,
                # Deterministic fetch never sets this for bot reactors.
                "author_thumbs_down": False,
            }
        ],
        "issue_comments": [],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
        )
    )

    assert code == 0
    assert summary["blocked_external_unresolved"] is True


# ----- HTTP error handling --------------------------------------------------


def test_422_is_soft_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    """GitHub refusing the approval (422) must not red the build."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"Can not approve your own pull request"}'),
    )
    _install_recorder(monkeypatch, responses={("POST", "/reviews"): error})

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert summary == {
        "run_mode": "production",
        "approved": False,
        "skipped": False,
        "already_approved": False,
        "blocked_external_unresolved": False,
        "blocked_comment_action": "none",
        "dismissed_approval": False,
    }


def test_non_422_failure_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews",
        code=500,
        msg="Server Error",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"boom"}'),
    )
    _install_recorder(monkeypatch, responses={("POST", "/reviews"): error})

    code, _ = _run(_common_args(tmp_path, findings=[]))

    assert code == 1


# ----- config / input failures ----------------------------------------------


def test_missing_gh_token_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.delenv("GH_TOKEN", raising=False)
    _install_recorder(monkeypatch)

    code, _ = _run(_common_args(tmp_path, findings=[]))

    assert code == 1


def test_findings_present_missing_token_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Findings still need GH_TOKEN: a prior approval must be dismissable."""
    monkeypatch.delenv("GH_TOKEN", raising=False)
    requests = _install_recorder(monkeypatch)
    findings = [_finding(id="22222222-2222-4222-8222-222222222222")]

    code, _ = _run(_common_args(tmp_path, findings=findings))

    assert code == 1
    assert requests == []


def test_missing_head_sha_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    unresolved = tmp_path / "comments" / "unresolved_comments.json"
    pr_summary = tmp_path / "pr_summary.json"
    pr_comments = tmp_path / "pr_comments.json"
    _write_findings(surviving, [])
    _write_unresolved_comments(unresolved, [])
    _write_pr_comments(pr_comments)
    pr_summary.parent.mkdir(parents=True, exist_ok=True)
    pr_summary.write_text("{}", encoding="utf-8")  # no head_sha

    code, _ = _run(
        [
            "--surviving-findings",
            str(surviving),
            "--unresolved-comments",
            str(unresolved),
            "--pr-comments",
            str(pr_comments),
            "--pr-summary",
            str(pr_summary),
            "--repo",
            "backend",
            "--pr-number",
            "259193",
            "--run-mode",
            "production",
        ]
    )

    assert code == 1


def test_pr_author_issue_comment_does_not_block_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-377: an author narrating their own PR must not withhold approval."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    unresolved = [
        _comment(
            comment_id=9001,
            comment_type="issue",
            path=None,
            line=None,
            author="quinnbudan",
            reason="Author says the helper still needs cleanup",
        )
    ]
    pr_comments = {
        "review_comments": [],
        "issue_comments": [
            {
                "id": 9001,
                "url": "https://github.com/Faire/backend/pull/259193#issuecomment-9001",
                "body": "Heads up: the helper here still needs a cleanup pass.",
                "author": "quinnbudan",
            }
        ],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
            pr_author="quinnbudan",
        )
    )

    assert code == 0
    assert summary["approved"] is True
    assert summary["blocked_external_unresolved"] is False
    assert any(r.get_method() == "POST" and "/reviews" in r.full_url for r in requests)


def test_reviewer_issue_comment_still_blocks_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-377 must not widen: a reviewer's top-level comment still blocks."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    unresolved = [
        _comment(
            comment_id=9002,
            comment_type="issue",
            path=None,
            line=None,
            author="carol",
            reason="Reviewer asked for a null check",
        )
    ]
    pr_comments = {
        "review_comments": [],
        "issue_comments": [
            {
                "id": 9002,
                "url": "https://github.com/Faire/backend/pull/259193#issuecomment-9002",
                "body": "Please add a null check before merging.",
                "author": "carol",
            }
        ],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
            pr_author="quinnbudan",
        )
    )

    assert code == 0
    assert summary["approved"] is False
    assert summary["blocked_external_unresolved"] is True


def test_pr_author_review_reply_does_not_block_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-377: author replies are gate context, never a blocking concern.

    They stay in `unresolved_gate` (flagged non-blocking) so the LLM can read
    "done" as closing the reviewer's root comment; if it lists one anyway,
    approve_pr must not honor it.
    """
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    unresolved = [
        _comment(comment_id=201, author="quinnbudan", reason="author replied 'done'")
    ]
    pr_comments = {
        "review_comments": [
            {
                "id": 200,
                "body": "This will NPE when the list is empty.",
                "author": "carol",
                "is_resolved": False,
                "in_reply_to_id": None,
                "author_thumbs_down": False,
            },
            {
                "id": 201,
                "body": "done",
                "author": "quinnbudan",
                "is_resolved": False,
                "in_reply_to_id": 200,
                "author_thumbs_down": False,
            },
        ],
        "issue_comments": [],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            pr_comments=pr_comments,
            pr_author="quinnbudan",
        )
    )

    assert code == 0
    assert summary["approved"] is True
    assert summary["blocked_external_unresolved"] is False


def test_approval_body_is_signed_when_secret_set(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert summary["approved"] is True
    review_req = [r for r in requests if r.get_method() == "POST"][-1]
    body = json.loads(review_req.data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert comment_signature.verify_body(body, "test-hmac-secret")
    assert comment_signature.canonical_unsigned(body) == approve_pr.APPROVAL_BODY


def test_signed_live_approval_is_not_reposted(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    secret = "test-hmac-secret"
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, secret)
    approval = {
        "id": 9101,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": comment_signature.sign_body(approve_pr.APPROVAL_BODY, secret),
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET"]
    assert summary["already_approved"] is True


def test_unsigned_live_approval_is_dismissed_when_withholding(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-223: withholding must dismiss a same-head unsigned pre-rollout
    APPROVE even after the HMAC secret is enabled — GitHub still counts it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    unresolved = [_comment()]
    approval = {
        "id": 9102,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    assert puts[0].full_url.endswith(
        "/repos/Faire/backend/pulls/259193/reviews/9102/dismissals"
    )
    assert summary["dismissed_approval"] is True
    assert summary["blocked_external_unresolved"] is True


def test_tampered_live_approval_is_dismissed_when_withholding(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A same-head APPROVE whose signed body was edited is still GitHub-live."""
    secret = "test-hmac-secret"
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, secret)
    signed = comment_signature.sign_body(approve_pr.APPROVAL_BODY, secret)
    unresolved = [_comment()]
    approval = {
        "id": 9103,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": signed.replace("no findings", "looks great"),
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=unresolved,
            head_sha="abcdef1234567890",
        )
    )

    assert code == 0
    puts = [r for r in requests if r.get_method() == "PUT"]
    assert len(puts) == 1
    assert puts[0].full_url.endswith(
        "/repos/Faire/backend/pulls/259193/reviews/9103/dismissals"
    )
    assert summary["dismissed_approval"] is True


def test_unsigned_live_approval_is_not_trusted_when_secret_set(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-223: an unsigned APPROVAL_BODY must not short-circuit a new signed
    approval once the HMAC secret is configured."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, "test-hmac-secret")
    approval = {
        "id": 9101,
        "user": {"login": "faire-review[bot]"},
        "state": "APPROVED",
        "body": approve_pr.APPROVAL_BODY,
        "commit_id": "abcdef1234567890",
        "submitted_at": "2026-06-05T00:00:00Z",
    }
    requests = _install_recorder(
        monkeypatch,
        responses={("GET", "/pulls/259193/reviews"): FakeResponse(payload=[approval])},
    )

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert summary["already_approved"] is False
    assert summary["approved"] is True
    assert any(r.get_method() == "POST" for r in requests)


def test_untrusted_faire_review_finding_withholds_even_if_llm_missed_it(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-223: a tampered Faire Review inline finding must still block.

    check_unresolved_comments may read the edited body as resolved. The HMAC
    failure is enough to withhold.
    """
    secret = "test-hmac-secret"
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, secret)
    signed = comment_signature.sign_body("SQL injection in query builder", secret)
    tampered = signed.replace("SQL injection", "Looks good to me")
    _install_recorder(monkeypatch)
    pr_comments = {
        "review_comments": [
            {
                "id": 42,
                "url": "https://github.com/Faire/backend/pull/1#discussion_r42",
                "path": "src/app.py",
                "line": 12,
                "body": tampered,
                "author": "faire-review[bot]",
                "is_resolved": False,
                "author_thumbs_down": False,
            }
        ],
        "issue_comments": [],
    }

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[],
            unresolved_comments=[],
            pr_comments=pr_comments,
        )
    )

    assert code == 0
    assert summary["approved"] is False
    assert summary["blocked_external_unresolved"] is True


# ----- shadow enforcement (VALI-832) -------------------------------------------

_SHADOW_AND_GATE_SKILLS = [
    {"id": "gate-review", "enforcement": "gate"},
    {"id": "ns/shadow-review", "enforcement": "shadow"},
]


def test_shadow_findings_do_not_withhold_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    shadow = _finding(id="11111111-1111-4111-8111-111111111111")
    shadow["skill_id"] = "ns/shadow-review"

    code, summary = _run(
        _common_args(tmp_path, findings=[shadow], skills=_SHADOW_AND_GATE_SKILLS)
    )

    assert code == 0
    assert [r.get_method() for r in requests] == ["GET", "POST"]
    assert summary["approved"] is True


def test_gate_findings_still_withhold_next_to_shadow_ones(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    shadow = _finding(id="11111111-1111-4111-8111-111111111111")
    shadow["skill_id"] = "ns/shadow-review"
    gate = _finding(id="22222222-2222-4222-8222-222222222222")
    gate["skill_id"] = "gate-review"

    code, summary = _run(
        _common_args(tmp_path, findings=[shadow, gate], skills=_SHADOW_AND_GATE_SKILLS)
    )

    assert code == 0
    assert summary["approved"] is False
    assert summary["skipped"] is True


def test_shadow_findings_withhold_without_manifest(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Without the manifest no skill is known to be shadow, so it withholds."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    shadow = _finding(id="11111111-1111-4111-8111-111111111111")
    shadow["skill_id"] = "ns/shadow-review"

    code, summary = _run(_common_args(tmp_path, findings=[shadow]))

    assert code == 0
    assert summary["approved"] is False


def test_failed_shadow_skill_still_withholds_approval(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """`--failed-skills` is a bare count, so a failure can't be pinned on the
    shadow skill: any failure still withholds."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)

    code, summary = _run(
        [
            *_common_args(tmp_path, findings=[], skills=_SHADOW_AND_GATE_SKILLS),
            "--failed-skills",
            "1",
        ]
    )

    assert code == 0
    assert summary["approved"] is False
