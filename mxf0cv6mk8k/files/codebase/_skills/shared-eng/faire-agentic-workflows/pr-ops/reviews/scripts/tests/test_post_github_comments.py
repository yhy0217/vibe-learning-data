"""Tests for post_github_comments.py."""

from __future__ import annotations

import io
import json
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import comment_signature
import finding_types
import post_github_comments
import pytest
import skill_health


def _badges(*labels: str) -> str:
    """The badge row the poster renders for `labels`, in order."""
    return " ".join(_badge(label) for label in labels)


def _badge(label: str) -> str:
    if label in ("P0", "P1", "P2", "P3"):
        return finding_types.render_priority_badge(int(label[1]))
    return finding_types.render_badge(label)


def _write_findings(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n", encoding="utf-8"
    )


def _write_pr_summary(path: Path, head_sha: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"head_sha": head_sha}) + "\n", encoding="utf-8")


def _write_summaries(path: Path, summaries: list[dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"summaries": summaries}) + "\n", encoding="utf-8")


def _finding(
    *,
    id: str,
    file_path: str = "src/app.py",
    line_range: list[int] | None = None,
    description: str = "Guard against None before dereferencing.",
    skill_id: str = "review-logic-correctness",
    confidence: float = 0.9,
    severity: float = 0.7,
) -> dict[str, Any]:
    return {
        "id": id,
        "skill_id": skill_id,
        "file_path": file_path,
        "line_range": line_range if line_range is not None else [12, 14],
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }


class FakeResponse:
    """Mimics urlopen() context manager — has .status and .read()."""

    def __init__(self, status: int = 201, payload: Any = None) -> None:
        self.status = status
        self._payload = payload if payload is not None else {"id": 100}

    def __enter__(self) -> "FakeResponse":
        return self

    def __exit__(self, *_args: object) -> None:
        return None

    def read(self) -> bytes:
        return json.dumps(self._payload).encode("utf-8")


def _install_recorder(
    monkeypatch: pytest.MonkeyPatch,
    *,
    responses: dict[str, FakeResponse | urllib.error.HTTPError] | None = None,
) -> list[urllib.request.Request]:
    """Stub urlopen to record calls and return canned responses by endpoint substring."""
    requests: list[urllib.request.Request] = []
    canned = responses or {}

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        assert timeout == post_github_comments.HTTP_TIMEOUT_SECONDS
        requests.append(request)
        url = request.full_url
        key = next((k for k in canned if k in url), None)
        if key is None:
            return FakeResponse()
        result = canned[key]
        if isinstance(result, urllib.error.HTTPError):
            raise result
        return result

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    return requests


def _run(argv: list[str]) -> tuple[int, dict[str, Any]]:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_github_comments.main(argv)
    return code, json.loads(stdout.getvalue() or "{}")


def _common_args(
    tmp_path: Path,
    *,
    findings: list[dict[str, Any]] | None = None,
    head_sha: str = "abcdef1234567890",
    run_mode: str = "production",
    skills: list[dict[str, Any]] | None = None,
    filtered: list[dict[str, Any]] | None = None,
    filtered_raw: str | None = None,
    summaries: list[dict[str, str]] | None = None,
) -> list[str]:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    pr_summary = tmp_path / "pr_summary.json"
    _write_findings(surviving, findings if findings is not None else [])
    _write_pr_summary(pr_summary, head_sha)
    args = [
        "--surviving-findings",
        str(surviving),
        "--pr-summary",
        str(pr_summary),
        "--repo",
        "backend",
        "--pr-number",
        "259193",
        "--run-mode",
        run_mode,
    ]
    if skills is not None:
        skills_path = tmp_path / "selected_skills_with_review_sets.json"
        skills_path.write_text(
            json.dumps({"merged_skills": skills}) + "\n", encoding="utf-8"
        )
        args.extend(["--skills-path", str(skills_path)])
    if filtered is not None or filtered_raw is not None:
        filtered_path = tmp_path / "conflict" / "filtered_findings.json"
        if filtered_raw is not None:
            filtered_path.parent.mkdir(parents=True, exist_ok=True)
            filtered_path.write_text(filtered_raw, encoding="utf-8")
        else:
            _write_findings(filtered_path, filtered or [])
        args.extend(["--filtered-findings", str(filtered_path)])
    if summaries is not None:
        summaries_path = tmp_path / "summaries" / "summaries.json"
        _write_summaries(summaries_path, summaries)
        args.extend(["--summaries", str(summaries_path)])
    return args


def _suppressed(
    *,
    canonical_id: str,
    file_path: str,
    line_range: list[int],
    id: str = "99999999-9999-4999-8999-999999999999",
) -> dict[str, Any]:
    """A dedup-suppressed sibling pointing back at its canonical finding."""
    entry = _finding(id=id, file_path=file_path, line_range=line_range)
    entry["grading_outcome"] = "filtered_dedup"
    entry["dedup_canonical_id"] = canonical_id
    return entry


# ----- mode gating ----------------------------------------------------------


def test_shadow_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, run_mode="shadow"))

    assert code == 0
    assert requests == []
    assert summary == {
        "run_mode": "shadow",
        "posted_inline": 0,
        "skipped_out_of_diff": 0,
        "skipped": True,
    }


def test_local_mode_is_noop(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, run_mode="local"))

    assert code == 0
    assert requests == []
    assert summary["skipped"] is True


# ----- empty findings -------------------------------------------------------


def test_empty_findings_posts_nothing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert requests == []
    assert summary == {
        "run_mode": "production",
        "posted_inline": 0,
        "skipped_out_of_diff": 0,
        "skipped": False,
    }


# ----- bulk-review happy path ----------------------------------------------


def test_bulk_review_groups_findings_into_one_review(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Multiple findings go out as a single review submission."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    review_response = FakeResponse(status=201, payload={"id": 4242})
    listing_response = FakeResponse(status=200, payload=[{"id": 101}, {"id": 102}])
    requests = _install_recorder(
        monkeypatch,
        responses={
            "/pulls/259193/reviews/4242/comments": listing_response,
            "/pulls/259193/reviews": review_response,
        },
    )
    findings = [
        _finding(id="11111111-1111-4111-8111-111111111111"),
        _finding(
            id="22222222-2222-4222-8222-222222222222",
            file_path="src/other.py",
            line_range=[5, 5],
        ),
    ]

    code, summary = _run(_common_args(tmp_path, findings=findings))

    assert code == 0
    # POST /reviews + GET /reviews/.../comments + 2 × (👍, 👎) reactions = 6
    assert len(requests) == 6
    review_req = requests[0]
    assert review_req.full_url.endswith("/repos/Faire/backend/pulls/259193/reviews")
    assert review_req.method == "POST"
    review_body = json.loads(review_req.data.decode("utf-8"))  # type: ignore[union-attr]
    assert review_body["commit_id"] == "abcdef1234567890"
    assert review_body["event"] == "COMMENT"
    # GitHub requires a non-empty `body` on COMMENT reviews; omitting it 422s.
    assert isinstance(review_body["body"], str) and review_body["body"]
    assert len(review_body["comments"]) == 2
    # Bulk comments must NOT carry per-comment commit_id — that's at review level.
    for comment in review_body["comments"]:
        assert "commit_id" not in comment
        assert comment["side"] == "RIGHT"

    first = review_body["comments"][0]
    assert first["path"] == "src/app.py"
    assert first["line"] == 14
    assert first["start_line"] == 12
    assert first["start_side"] == "RIGHT"
    assert first["body"].startswith(
        _badges("P1", "review-logic-correctness") + "\n\n> [!CAUTION]\n"
    )
    assert "> Guard against None before dereferencing." in first["body"]
    assert (
        "[//]: # (faire-review-finding-id: 11111111-1111-4111-8111-111111111111)"
        in first["body"]
    )
    assert "[//]: # (faire-review-bot)" in first["body"]

    # GET listing call retrieves comment IDs
    list_req = requests[1]
    assert list_req.method == "GET"
    assert "/pulls/259193/reviews/4242/comments" in list_req.full_url

    # Reactions seeded for both comments (id 101 then 102), 👍 then 👎 each.
    reaction_targets = [(req.full_url, req.method) for req in requests[2:]]
    reaction_payloads = [
        json.loads(req.data.decode("utf-8"))["content"]  # type: ignore[union-attr]
        for req in requests[2:]
    ]
    assert reaction_payloads == ["+1", "-1", "+1", "-1"]
    assert all(
        "/repos/Faire/backend/pulls/comments/101/reactions" in url
        or "/repos/Faire/backend/pulls/comments/102/reactions" in url
        for url, method in reaction_targets
    )

    assert summary == {
        "run_mode": "production",
        "posted_inline": 2,
        "skipped_out_of_diff": 0,
        "skipped": False,
    }


def test_bulk_review_folds_in_skill_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREL-423: hidden-only skill `summary` strings fold into the bulk
    review's body instead of posting as a separate top-level PR comment."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(
        monkeypatch,
        responses={
            "/pulls/259193/reviews/4242/comments": FakeResponse(
                status=200, payload=[{"id": 101}]
            ),
            "/pulls/259193/reviews": FakeResponse(status=201, payload={"id": 4242}),
        },
    )
    finding = _finding(id="11111111-1111-4111-8111-111111111111")

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[finding],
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
    review_req = next(
        r for r in requests if r.full_url.endswith("/pulls/259193/reviews")
    )
    review_body = json.loads(review_req.data.decode("utf-8"))  # type: ignore[union-attr]
    body = review_body["body"]
    assert body.startswith(post_github_comments.BULK_REVIEW_BODY)
    assert "[//]: # (agentic-testing-candidate v8: no test pins the new branch)" in body
    assert "`agentic-testing-check-android`" in body
    assert "owned by the `AI_TOOLS` pod" in body
    # No standalone summary comment is posted — everything went in the review.
    assert not any(req.full_url.endswith("/issues/259193/comments") for req in requests)
    assert post_github_comments.is_findings_review_body(body)


def test_bulk_review_leaves_out_visible_summaries(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Visible summaries live in each skill's own summary comment
    (post_summary_comments.py), edited in place, not in every round's review."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="12121212-1212-4121-8121-121212121212")

    code, _summary = _run(
        _common_args(
            tmp_path,
            findings=[finding],
            summaries=[{"skill_id": "data-pr-review-peer", "summary": "## Review"}],
        )
    )

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert body == post_github_comments.FINDINGS_REVIEW_BODY


def test_findings_review_body_prefix_matches_with_folded_summaries() -> None:
    """`is_findings_review_body` must recognize a body carrying a summaries
    section, not just the exact fixed string (CREL-423)."""
    from summaries_artifact import render_summaries_block

    block = render_summaries_block(
        [{"skill_id": "some-skill", "summary": "All good here."}]
    )
    body = post_github_comments.BULK_REVIEW_BODY + block

    assert post_github_comments.is_findings_review_body(body)
    # Unrelated bodies still don't match.
    assert not post_github_comments.is_findings_review_body(
        "🤖 *Faire Review (AI) — no findings on the reviewed diff. Approving.*"
    )
    assert not post_github_comments.is_findings_review_body("random text")


def test_findings_review_body_recognizes_reviews_with_and_without_callout() -> None:
    """Reviews posted before the feedback callout moved into the review body
    must still resolve as findings reviews, alongside the new body."""
    assert post_github_comments.is_findings_review_body(
        post_github_comments.BULK_REVIEW_BODY
    )
    assert post_github_comments.is_findings_review_body(
        post_github_comments.FINDINGS_REVIEW_BODY
    )
    assert post_github_comments.FEEDBACK_CALLOUT in (
        post_github_comments.FINDINGS_REVIEW_BODY
    )


def test_oversized_line_range_collapses_to_single_line(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Ranges wider than 5 lines must not produce huge GitHub comment blocks."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="33333333-3333-4333-8333-333333333333",
        line_range=[80, 221],
    )

    code, _summary = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    review_body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment = review_body["comments"][0]
    assert comment["line"] == 221
    assert "start_line" not in comment


def test_single_line_range_omits_start_fields(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="22222222-2222-4222-8222-222222222222", line_range=[42, 42])

    code, _summary = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    review_body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment = review_body["comments"][0]
    assert comment["line"] == 42
    assert "start_line" not in comment
    assert "start_side" not in comment


def test_reaction_seed_failure_is_non_fatal(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """If reaction seeding 4xx's, the comment still counts as posted."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    reaction_error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/comments/100/reactions",
        code=403,
        msg="Forbidden",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"no reaction permission"}'),
    )
    _install_recorder(monkeypatch, responses={"/reactions": reaction_error})
    finding = _finding(id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")

    code, summary = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    assert summary["posted_inline"] == 1


def test_listing_failure_is_non_fatal(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """If GET review-comments listing fails, the review still counts as posted."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    review_response = FakeResponse(status=201, payload={"id": 4242})
    listing_error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews/4242/comments",
        code=500,
        msg="Server Error",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"boom"}'),
    )
    requests = _install_recorder(
        monkeypatch,
        responses={
            "/reviews/4242/comments": listing_error,
            "/reviews": review_response,
        },
    )
    finding = _finding(id="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")

    code, summary = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    # POST /reviews + GET listing (failed) — no reaction seeding when listing fails.
    assert len(requests) == 2
    assert summary["posted_inline"] == 1


# ----- attribution / skill-id handling -------------------------------------


def test_footer_without_owner_is_only_the_feedback_link(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """With no product area the line under the rule is just the feedback link."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="cccccccc-cccc-4ccc-8ccc-cccccccccccc",
        skill_id="review-logic-correctness",
    )

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert (
        "\n<sub>[Feedback? #ai-code-review]"
        "(https://faire.enterprise.slack.com/archives/C08RBQEQQ5U)</sub>\n"
    ) in comment_body
    assert "Faire Review (AI)" not in comment_body
    assert "👍" not in comment_body
    assert "[`review-logic-correctness`]" not in comment_body


@pytest.mark.parametrize(
    "severity,expected_prefix",
    [
        (1.0, _badges("P0", "review-logic-correctness") + "\n\n> [!CAUTION]\n"),
        (0.75, _badges("P1", "review-logic-correctness") + "\n\n> [!CAUTION]\n"),
        (0.5, _badges("P2", "review-logic-correctness") + "\n\n> [!WARNING]\n"),
        (0.25, _badges("P3", "review-logic-correctness") + "\n\nGuard against"),
    ],
)
def test_comment_body_opens_with_badges_and_severity_alert(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    severity: float,
    expected_prefix: str,
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee",
        severity=severity,
    )

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert comment_body.startswith(expected_prefix)


def test_comment_body_bolds_lead_sentence_as_tldr(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="abababab-abab-4bab-8bab-abababababab",
        severity=0.5,
        description=(
            "Retries stop after the token expires.\n\n"
            "`refresh()` returns before `retry()` runs, so the loop exits."
        ),
    )

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert comment_body.startswith(
        _badges("P2", "review-logic-correctness") + "\n\n"
        "> [!WARNING]\n"
        "> **Retries stop after the token expires.**\n"
        ">\n"
        "> `refresh()` returns before `retry()` runs, so the loop exits.\n"
    )


def test_comment_body_full_layout() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "languages-python",
            "description": "Lead.\n\nDetail.",
            "severity": 0.75,
            "product_area": "AI_TOOLS",
        }
    )

    assert body == (
        _badges("P1", "languages-python") + "\n"
        "\n"
        "> [!CAUTION]\n"
        "> **Lead.**\n"
        ">\n"
        "> Detail.\n"
        "\n"
        f"<sub>{post_github_comments.FEEDBACK_CHANNEL_LINK}</sub>\n"
        "\n"
        "[//]: # (faire-review-finding-id: f-1)\n"
        "[//]: # (faire-review-skill-id: languages-python)\n"
        "[//]: # (faire-review-product-area: AI_TOOLS)\n"
        "[//]: # (faire-review-bot)\n"
    )


def test_comment_body_names_the_review_engine_step_in_a_trailer() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "review-retries",
            "description": "Lead.",
            "severity": 0.5,
            "engine_trace": {
                "run_id": "run-1",
                "lens": "review-retries",
                "model": "anthropic/claude-sonnet-5-5",
                "prompt_hash": "sha256:ab12",
            },
        }
    )

    assert body.endswith(
        "[//]: # (faire-review-skill-id: review-retries)\n"
        "[//]: # (faire-review-engine-trace: run_id=run-1 lens=review-retries"
        " model=anthropic/claude-sonnet-5-5 prompt_hash=sha256:ab12)\n"
        "[//]: # (faire-review-bot)\n"
    )


def test_engine_trace_values_cannot_close_the_trailer() -> None:
    trailer = post_github_comments._engine_trace_trailer(
        {"engine_trace": {"run_id": "a) [x](y", "lens": "l", "model": "m"}}
    )

    assert trailer == (
        "[//]: # (faire-review-engine-trace: run_id=a___x__y lens=l model=m"
        " prompt_hash=)"
    )


def test_comment_body_has_no_engine_trailer_without_a_trace() -> None:
    body = post_github_comments._format_comment_body(
        {"id": "f-1", "skill_id": "s", "description": "Lead.", "severity": 0.5}
    )

    assert "faire-review-engine-trace" not in body


def test_comment_body_keeps_occurrences_outside_the_alert() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "languages-python",
            "description": "Lead.",
            "severity": 0.5,
            "occurrences": ["[`a.py:3`](https://example/a.py#L3)"],
        }
    )

    assert (
        "> [!WARNING]\n> Lead.\n\n<details>\n"
        "<summary><b>This also applies at 1 other site</b></summary>\n\n"
        "- [`a.py:3`](https://example/a.py#L3)\n"
    ) in body


@pytest.mark.parametrize(
    "severity", [None, "high", True, -1.0, float("nan"), float("inf"), float("-inf")]
)
def test_comment_body_without_usable_severity_uses_note_and_skill_badge_only(
    severity: object,
) -> None:
    body = post_github_comments._format_comment_body(
        {"id": "f-1", "skill_id": "kotlin-testing", "description": "Lead."}
        | ({} if severity is None else {"severity": severity})
    )

    assert body.startswith(_badges("kotlin-testing") + "\n\n> [!NOTE]\n> Lead.\n")


def test_comment_badges_escape_html_in_skill_id() -> None:
    body = post_github_comments._format_comment_body(
        {"id": "f-1", "skill_id": "a<b>&c", "description": "Lead.", "severity": 0.25}
    )

    assert body.startswith(_badges("P3", "a<b>&c") + "\n\n")
    badge_row = body.split("\n\n", 1)[0]
    assert 'alt="a&lt;b&gt;&amp;c"' in badge_row
    assert "a<b>" not in badge_row


def test_comment_alert_quotes_every_description_line() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "description": "Lead.\r\n\r\n```kotlin\nval x = 1\n\nval y = 2\n```",
            "severity": 0.5,
        }
    )

    assert (
        "> [!WARNING]\n> **Lead.**\n>\n> ```kotlin\n> val x = 1\n>\n> val y = 2\n> ```\n\n<sub>"
    ) in body


def test_comment_body_renders_current_fields_over_stale_description(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Dedup rewrites the fields and leaves the `description` composed before it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="cdcdcdcd-cdcd-4dcd-8dcd-cdcdcdcdcdcd",
        severity=0.5,
        description="**Problem:** Pre-dedup wording.",
    )
    finding["problem_summary"] = "Retries stop after the token expires."
    finding["problem_details"] = "Merged wording from the duplicates."
    finding["action"] = "Call `retry()` before `refresh()` returns."

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert comment_body.startswith(
        _badges("P2", "review-logic-correctness") + "\n\n"
        "> [!WARNING]\n"
        "> **Problem:** Retries stop after the token expires.\n"
        "\n"
        "**Description:** Merged wording from the duplicates.\n"
        "\n"
        "**Suggested action:** Call `retry()` before `refresh()` returns.\n"
        "\n"
        "<sub>"
    )
    assert "Pre-dedup wording" not in comment_body


def test_comment_body_accepts_structured_finding_without_description(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="efefefef-efef-4fef-8fef-efefefefefef", severity=0.5)
    del finding["description"]
    finding["problem_summary"] = "Retries stop after the token expires."
    finding["action"] = "Call `retry()` first."

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    assert body["comments"][0]["body"].startswith(
        _badges("P2", "review-logic-correctness") + "\n\n"
        "> [!WARNING]\n"
        "> **Problem:** Retries stop after the token expires.\n"
        "\n"
        "**Suggested action:** Call `retry()` first.\n"
        "\n"
        "<sub>"
    )


def _structured_finding(**fields: object) -> dict[str, object]:
    return {
        "id": "f-1",
        "skill_id": "languages-python",
        "severity": 0.5,
        "problem_summary": "Retries stop after the token expires.",
        **fields,
    }


def test_structured_comment_labels_each_field() -> None:
    body = post_github_comments._format_comment_body(
        _structured_finding(
            problem_details="`refresh()` returns first.\n\nSo `retry()` never runs.",
            action="Call `retry()` first.\r\n\r\nThen return.",
        )
    )

    assert (
        "> [!WARNING]\n"
        "> **Problem:** Retries stop after the token expires.\n"
        "\n"
        "**Description:** `refresh()` returns first.\n"
        "\n"
        "So `retry()` never runs.\n"
        "\n"
        "**Suggested action:** Call `retry()` first.\n"
        "\n"
        "Then return.\n"
        "\n"
        "<sub>"
    ) in body


def test_structured_comment_without_action_ends_after_the_details() -> None:
    body = post_github_comments._format_comment_body(
        _structured_finding(problem_details="`refresh()` returns first.")
    )

    assert (
        "> [!WARNING]\n"
        "> **Problem:** Retries stop after the token expires.\n"
        "\n"
        "**Description:** `refresh()` returns first.\n"
        "\n"
        "<sub>"
    ) in body


def test_structured_comment_collapses_a_long_description() -> None:
    details = "x" * (post_github_comments.MAX_INLINE_DESCRIPTION_CHARS + 1)
    body = post_github_comments._format_comment_body(
        _structured_finding(problem_details=details, action="Retry.")
    )

    assert (
        "> **Problem:** Retries stop after the token expires.\n"
        "\n"
        "<details>\n"
        "<summary><b>Description</b></summary>\n"
        "\n"
        f"{details}\n"
        "\n"
        "</details>\n"
        "\n"
        "**Suggested action:** Retry.\n"
    ) in body


def test_structured_comment_keeps_a_description_at_the_limit_inline() -> None:
    details = "x" * post_github_comments.MAX_INLINE_DESCRIPTION_CHARS
    body = post_github_comments._format_finding(
        _structured_finding(problem_details=details)
    )

    assert f"**Description:** {details}" in body
    assert "<details>" not in body


@pytest.mark.parametrize(
    ("action", "rendered"),
    [
        pytest.param(
            "```suggestion\nretry()\nreturn\n```",
            "**Suggested action:**\n\n```suggestion\nretry()\nreturn\n```",
            id="suggestion-only",
        ),
        pytest.param(
            "Call `retry()` first:\n\n```suggestion\nretry()\n\nreturn\n```",
            "**Suggested action:** Call `retry()` first:\n\n"
            "```suggestion\nretry()\n\nreturn\n```",
            id="prose-then-suggestion",
        ),
        pytest.param(
            "Swap the calls:\n\n~~~python\n> not a quote\n~~~\n\nThen rerun.",
            "**Suggested action:** Swap the calls:\n\n"
            "~~~python\n> not a quote\n~~~\n\nThen rerun.",
            id="text-after-the-fence",
        ),
    ],
)
def test_structured_comment_keeps_fenced_action_on_its_own_line(
    action: str, rendered: str
) -> None:
    body = post_github_comments._format_comment_body(_structured_finding(action=action))

    assert (
        "> [!WARNING]\n> **Problem:** Retries stop after the token expires.\n\n"
        f"{rendered}\n\n<sub>"
    ) in body


def test_structured_comment_keeps_occurrences_below_the_action() -> None:
    body = post_github_comments._format_comment_body(
        _structured_finding(
            action="Call `retry()` first.",
            occurrences=["[`a.py:3`](https://example/a.py#L3)"],
        )
    )

    assert (
        "**Suggested action:** Call `retry()` first.\n\n<details>\n"
        "<summary><b>This also applies at 1 other site</b></summary>\n\n"
        "- [`a.py:3`](https://example/a.py#L3)\n"
    ) in body


@pytest.mark.parametrize(
    ("fields", "rendered"),
    [
        pytest.param(
            {"problem_details": "The log shows:\n\n```\nTimeout", "action": "Retry."},
            "**Description:** The log shows:\n\n```\nTimeout\n```\n\n"
            "**Suggested action:** Retry.\n\n<sub>",
            id="details",
        ),
        pytest.param(
            {"action": "Use this:\n\n````suggestion\nretry()\n```"},
            "**Suggested action:** Use this:\n\n"
            "````suggestion\nretry()\n```\n````\n\n<sub>",
            id="action-with-a-shorter-closing-fence",
        ),
        pytest.param(
            {"problem_details": "~~~\n```\n~~~", "action": "Retry."},
            "**Description:**\n\n~~~\n```\n~~~\n\n"
            "**Suggested action:** Retry.\n\n<sub>",
            id="other-fence-kind-inside-a-closed-fence",
        ),
    ],
)
def test_structured_comment_closes_an_open_code_fence(
    fields: dict[str, str], rendered: str
) -> None:
    body = post_github_comments._format_comment_body(_structured_finding(**fields))

    assert f"> **Problem:** Retries stop after the token expires.\n\n{rendered}" in body


@pytest.mark.parametrize(
    "description",
    [
        pytest.param("Guard against None before dereferencing.", id="one-paragraph"),
        pytest.param("Lead.\n\n   ", id="blank-detail"),
        pytest.param("First line\nsecond line.\n\nDetail.", id="multi-line-lead"),
        pytest.param("x" * 301 + "\n\nDetail.", id="long-lead"),
        pytest.param("Already **bold** lead.\n\nDetail.", id="own-emphasis"),
        pytest.param("- a list item\n\nDetail.", id="list"),
        pytest.param("1. step one\n\nDetail.", id="numbered-list"),
        pytest.param("```python\nx = 1\n```\n\nDetail.", id="code-fence"),
        pytest.param("# Heading\n\nDetail.", id="heading"),
        pytest.param("> quoted\n\nDetail.", id="quote"),
        pytest.param("| a | b |\n\nDetail.", id="table"),
        pytest.param("<details>\n\nDetail.", id="html"),
    ],
)
def test_format_description_leaves_non_tldr_leads_unchanged(description: str) -> None:
    assert post_github_comments._format_description(description) == description


def test_format_description_bolds_codex_title_and_body() -> None:
    """codex_review findings are `title` + blank line + `body`."""
    description = "Missing null check on `user`\n\nThe handler dereferences it."

    assert post_github_comments._format_description(description) == (
        "**Missing null check on `user`**\n\nThe handler dereferences it."
    )


def test_footer_leaves_skill_id_to_badges_and_trailer(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The skill id shows in the badge row and hidden trailer, not the footer."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="dddddddd-dddd-4ddd-8ddd-dddddddddddd",
        skill_id="review-security",
    )

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert "[`review-security`]" not in comment_body
    assert "[//]: # (faire-review-skill-id: review-security)" in comment_body
    footer = comment_body.split("\n<sub>", 1)[1].split("</sub>", 1)[0]
    assert footer == post_github_comments.FEEDBACK_CHANNEL_LINK
    assert "\n---\n" not in comment_body


def test_owning_pod_from_finding_goes_only_in_the_trailer(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """`product_area` is kept in the hidden trailer and left out of the footer."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        skill_id="secret-review",
    )
    finding["product_area"] = "SECURITY"

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert (
        f"\n<sub>{post_github_comments.FEEDBACK_CHANNEL_LINK}</sub>\n"
    ) in comment_body
    assert "Owned by the" not in comment_body
    assert "[//]: # (faire-review-product-area: SECURITY)" in comment_body


def test_owning_pod_from_skills_manifest_goes_in_the_trailer(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """`--skills-path` supplies ownership when the finding itself has none."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
        skill_id="secret-review",
    )

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[finding],
            skills=[{"id": "secret-review", "product_area": "SECURITY"}],
        )
    )

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert "[//]: # (faire-review-product-area: SECURITY)" in comment_body


def test_skills_manifest_overrides_finding_product_area(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """SKILL.md ownership on the manifest wins over a stale finding field."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="cccccccc-cccc-4ccc-8ccc-cccccccccccc",
        skill_id="secret-review",
    )
    finding["product_area"] = "HALLUCINATED"

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[finding],
            skills=[{"id": "secret-review", "product_area": "SECURITY"}],
        )
    )

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert "[//]: # (faire-review-product-area: SECURITY)" in comment_body
    assert "HALLUCINATED" not in comment_body


def test_default_skill_footer_shows_neither_owner_nor_skill_id(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The default reviewer's footer is the feedback link alone."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="dddddddd-dddd-4ddd-8ddd-dddddddddddd")
    finding["product_area"] = "AI_TOOLS"

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert "[`review-logic-correctness`]" not in comment_body
    assert "Owned by the" not in comment_body
    footer = comment_body.split("\n<sub>", 1)[1].split("</sub>", 1)[0]
    assert footer == post_github_comments.FEEDBACK_CHANNEL_LINK
    assert "[//]: # (faire-review-product-area: AI_TOOLS)" in comment_body


def test_missing_owner_omits_product_area_trailer(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee")

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    comment_body = body["comments"][0]["body"]
    assert "faire-review-product-area" not in comment_body
    assert "Owned by the" not in comment_body


# ----- fallback on bulk-review 422 ------------------------------------------


def test_bulk_422_falls_back_to_per_comment_posting(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """When the bulk review is 422'd, per-comment posting identifies which finding is bad."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    bulk_error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"line not part of diff"}'),
    )
    per_comment_error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/comments",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"line not part of diff"}'),
    )
    # First finding posts cleanly (id 200), second is out-of-diff.
    call_state = {"comment_post_idx": 0}

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        assert timeout == post_github_comments.HTTP_TIMEOUT_SECONDS
        url = request.full_url
        if "/pulls/259193/reviews" in url and "/reviews/" not in url:
            raise bulk_error
        if url.endswith("/pulls/259193/comments"):
            idx = call_state["comment_post_idx"]
            call_state["comment_post_idx"] += 1
            if idx == 0:
                return FakeResponse(status=201, payload={"id": 200})
            raise per_comment_error
        if "/reactions" in url:
            return FakeResponse(status=201)
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    findings = [
        _finding(id="eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee"),
        _finding(
            id="ffffffff-ffff-4fff-8fff-ffffffffffff",
            file_path="src/other.py",
            line_range=[99, 99],
        ),
    ]

    code, summary = _run(_common_args(tmp_path, findings=findings))

    assert code == 0
    assert summary == {
        "run_mode": "production",
        "posted_inline": 1,
        "skipped_out_of_diff": 1,
        "skipped": False,
    }


def test_bulk_422_fallback_posts_summaries_as_standalone_comment(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREL-423: when the bulk review is rejected, there is no single review
    body left to fold summaries into, so they fall back to a standalone
    comment (the pre-CREL-423 behavior) rather than being silently dropped."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    bulk_error = urllib.error.HTTPError(
        url="https://api.github.com/repos/Faire/backend/pulls/259193/reviews",
        code=422,
        msg="Unprocessable Entity",
        hdrs=None,  # type: ignore[arg-type]
        fp=io.BytesIO(b'{"message":"line not part of diff"}'),
    )
    requests: list[urllib.request.Request] = []

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        requests.append(request)
        url = request.full_url
        if "/pulls/259193/reviews" in url and "/reviews/" not in url:
            raise bulk_error
        if url.endswith("/pulls/259193/comments"):
            return FakeResponse(status=201, payload={"id": 200})
        if url.endswith("/issues/259193/comments"):
            return FakeResponse(status=201, payload={"id": 300})
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)
    finding = _finding(id="eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee")

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[finding],
            summaries=[
                {
                    "skill_id": "some-skill",
                    "summary": "[//]: # (test-coverage-quality v4 unit=sufficient: covered)",
                }
            ],
        )
    )

    assert code == 0
    assert summary["posted_inline"] == 1
    fallback_req = next(
        r for r in requests if r.full_url.endswith("/issues/259193/comments")
    )
    fallback_body = json.loads(fallback_req.data.decode("utf-8"))["body"]  # type: ignore[union-attr]
    assert (
        "[//]: # (test-coverage-quality v4 unit=sufficient: covered)" in fallback_body
    )
    assert "`some-skill`" in fallback_body


def test_bulk_non_422_failure_exits_1(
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
    _install_recorder(monkeypatch, responses={"/reviews": error})
    finding = _finding(id="66666666-6666-4666-8666-666666666666")

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 1


# ----- failures -------------------------------------------------------------


def test_missing_head_sha_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    pr_summary = tmp_path / "pr_summary.json"
    _write_findings(surviving, [_finding(id="44444444-4444-4444-8444-444444444444")])
    pr_summary.parent.mkdir(parents=True, exist_ok=True)
    pr_summary.write_text("{}", encoding="utf-8")  # no head_sha

    code, _ = _run(
        [
            "--surviving-findings",
            str(surviving),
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


def test_missing_gh_token_exits_1(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.delenv("GH_TOKEN", raising=False)
    _install_recorder(monkeypatch)
    finding = _finding(id="55555555-5555-4555-8555-555555555555")

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 1


def test_inline_and_bulk_bodies_are_signed_when_secret_set(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    secret = "test-hmac-secret"
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, secret)
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")

    code, _ = _run(_common_args(tmp_path, findings=[finding]))

    assert code == 0
    review_body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    assert comment_signature.verify_body(review_body["body"], secret)
    assert (
        comment_signature.canonical_unsigned(review_body["body"])
        == post_github_comments.FINDINGS_REVIEW_BODY
    )
    comment_body = review_body["comments"][0]["body"]
    assert comment_signature.verify_body(comment_body, secret)
    assert "[//]: # (faire-review-bot)" in comment_body


# ----- occurrence lists (CREV-402) ------------------------------------------


def _first_comment_body(requests: list[Any]) -> str:
    body = json.loads(requests[0].data.decode("utf-8"))
    return str(body["comments"][0]["body"])


def test_occurrence_list_names_dedup_suppressed_sibling_sites(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The canonical comment lists the sites dedup folded into it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.delenv("GITHUB_REPOSITORY_OWNER", raising=False)
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="11111111-1111-4111-8111-111111111111")

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[
                _suppressed(
                    canonical_id=canonical["id"],
                    file_path="src/loader.py",
                    line_range=[40, 40],
                    id="22222222-2222-4222-8222-222222222222",
                ),
                _suppressed(
                    canonical_id=canonical["id"],
                    file_path="src/populator.py",
                    line_range=[88, 92],
                    id="33333333-3333-4333-8333-333333333333",
                ),
            ],
        )
    )

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert (
        "<summary><b>This also applies at 2 other sites</b></summary>" in comment_body
    )
    blob = "https://github.com/Faire/backend/blob/abcdef1234567890"
    assert f"- [`src/loader.py:40`]({blob}/src/loader.py#L40)" in comment_body
    assert (
        f"- [`src/populator.py:88-92`]({blob}/src/populator.py#L88-L92)" in comment_body
    )


def test_occurrence_list_absent_without_suppressed_siblings(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A finding that stands alone gets no occurrence block."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="44444444-4444-4444-8444-444444444444")

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=[]))

    assert code == 0
    assert "This also applies at" not in _first_comment_body(requests)


def test_occurrence_list_ignores_other_canonicals(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A sibling pointing at a different canonical is not listed here."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="55555555-5555-4555-8555-555555555555")

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[
                _suppressed(
                    canonical_id="66666666-6666-4666-8666-666666666666",
                    file_path="src/unrelated.py",
                    line_range=[10, 10],
                )
            ],
        )
    )

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert "src/unrelated.py" not in comment_body
    assert "This also applies at" not in comment_body


def test_existing_comment_suppressions_are_not_listed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Suppressions against an existing PR comment carry no canonical pointer.

    They must not appear under any finding: that concern is already on the PR.
    """
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="77777777-7777-4777-8777-777777777777")
    against_existing = _finding(
        id="88888888-8888-4888-8888-888888888888",
        file_path="src/already_flagged.py",
        line_range=[5, 5],
    )
    against_existing["grading_outcome"] = "filtered_dedup"
    against_existing["dedup_reason"] = "matches an existing reviewer comment"

    code, _ = _run(
        _common_args(tmp_path, findings=[canonical], filtered=[against_existing])
    )

    assert code == 0
    assert "src/already_flagged.py" not in _first_comment_body(requests)


def test_occurrence_list_drops_the_canonicals_own_site(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The anchor line is already the comment's location; don't repeat it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(
        id="aaaa1111-1111-4111-8111-111111111111",
        file_path="src/app.py",
        line_range=[12, 14],
    )

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[
                _suppressed(
                    canonical_id=canonical["id"],
                    file_path="src/app.py",
                    line_range=[12, 14],
                )
            ],
        )
    )

    assert code == 0
    assert "This also applies at" not in _first_comment_body(requests)


def test_occurrence_list_collapses_repeat_sites(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Two skills flagging one line list that line once."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="bbbb1111-1111-4111-8111-111111111111")
    repeats = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/loader.py",
            line_range=[40, 40],
            id=f"cccc{n}111-1111-4111-8111-111111111111",
        )
        for n in range(2)
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=repeats))

    assert code == 0
    assert _first_comment_body(requests).count("`src/loader.py:40`") == 1


def test_occurrence_list_merges_overlapping_ranges(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Near-identical ranges in one file list once, as their union."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="bbbb2222-1111-4111-8111-111111111111")
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/header.tsx",
            line_range=line_range,
            id=f"cccc{n}222-1111-4111-8111-111111111111",
        )
        for n, line_range in enumerate([[57, 60], [57, 59], [60, 63]])
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert comment_body.count("- [`src/header.tsx:") == 1
    assert "- [`src/header.tsx:57-63`" in comment_body


def test_occurrence_list_merges_adjacent_ranges(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Ranges that touch without sharing a line list once, as their union."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="bbbb5555-1111-4111-8111-111111111111")
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/header.tsx",
            line_range=line_range,
            id=f"cccc{n}555-1111-4111-8111-111111111111",
        )
        for n, line_range in enumerate([[61, 62], [57, 60]])
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert comment_body.count("- [`src/header.tsx:") == 1
    assert "- [`src/header.tsx:57-62`" in comment_body


def test_occurrence_list_keeps_ranges_with_a_gap(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Ranges with at least one line between them stay separate, in line order."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="bbbb3333-1111-4111-8111-111111111111")
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/header.tsx",
            line_range=line_range,
            id=f"cccc{n}333-1111-4111-8111-111111111111",
        )
        for n, line_range in enumerate([[62, 63], [57, 60]])
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    first = comment_body.index("- [`src/header.tsx:57-60`")
    second = comment_body.index("- [`src/header.tsx:62-63`")
    assert first < second


def test_occurrence_list_drops_ranges_overlapping_the_canonicals_site(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A sibling that overlaps the anchor, but is not equal to it, is dropped."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(
        id="bbbb4444-1111-4111-8111-111111111111",
        file_path="src/header.tsx",
        line_range=[57, 60],
    )
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/header.tsx",
            line_range=[57, 59],
            id="cccc0444-1111-4111-8111-111111111111",
        ),
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/other.tsx",
            line_range=[57, 59],
            id="cccc1444-1111-4111-8111-111111111111",
        ),
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert "src/header.tsx:57-59" not in comment_body
    assert "- [`src/other.tsx:57-59`" in comment_body


def test_occurrence_list_keeps_a_site_that_touches_a_dropped_one(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Dropping a sibling on the anchor does not take its neighbours with it."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(
        id="bbbb6666-1111-4111-8111-111111111111",
        file_path="src/header.tsx",
        line_range=[57, 60],
    )
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path="src/header.tsx",
            line_range=line_range,
            id=f"cccc{n}666-1111-4111-8111-111111111111",
        )
        for n, line_range in enumerate([[50, 56], [57, 59], [59, 62]])
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert comment_body.count("- [`src/header.tsx:") == 1
    assert "- [`src/header.tsx:50-56`" in comment_body


def test_occurrence_list_truncates_beyond_the_cap(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A very large class is capped so the finding itself stays readable."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="dddd1111-1111-4111-8111-111111111111")
    overflow = post_github_comments.MAX_RENDERED_OCCURRENCES + 3
    siblings = [
        _suppressed(
            canonical_id=canonical["id"],
            file_path=f"src/site_{n}.py",
            line_range=[n + 1, n + 1],
            id=f"{n:08d}-1111-4111-8111-111111111111",
        )
        for n in range(overflow)
    ]

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=siblings))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert comment_body.count("- [`src/site_") == (
        post_github_comments.MAX_RENDERED_OCCURRENCES
    )
    assert "- …and 3 more." in comment_body
    assert f"This also applies at {overflow} other sites" in comment_body


def test_malformed_sibling_is_skipped_not_fatal(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A junk entry drops out; the well-formed sibling still lists."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="eeee1111-1111-4111-8111-111111111111")
    junk = _suppressed(
        canonical_id=canonical["id"],
        file_path="src/junk.py",
        line_range=[1, 1],
    )
    junk["line_range"] = "not-a-range"
    good = _suppressed(
        canonical_id=canonical["id"],
        file_path="src/good.py",
        line_range=[7, 7],
        id="ffff1111-1111-4111-8111-111111111111",
    )

    code, _ = _run(_common_args(tmp_path, findings=[canonical], filtered=[junk, good]))

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert "src/junk.py" not in comment_body
    assert "- [`src/good.py:7`](" in comment_body


@pytest.mark.parametrize(
    "raw",
    ["{not json", '{"findings": "nope"}', "[]"],
)
def test_unreadable_filtered_artifact_still_posts(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, raw: str
) -> None:
    """Occurrence lists are decoration — a bad artifact never blocks posting."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="12341111-1111-4111-8111-111111111111")

    code, summary = _run(_common_args(tmp_path, findings=[canonical], filtered_raw=raw))

    assert code == 0
    assert summary["posted_inline"] == 1
    assert "This also applies at" not in _first_comment_body(requests)


def test_missing_filtered_artifact_still_posts(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The flag may point at a path that was never written."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="56781111-1111-4111-8111-111111111111")
    args = _common_args(tmp_path, findings=[canonical])
    args.extend(["--filtered-findings", str(tmp_path / "conflict" / "absent.json")])

    code, summary = _run(args)

    assert code == 0
    assert summary["posted_inline"] == 1
    assert "This also applies at" not in _first_comment_body(requests)


def test_occurrence_block_is_inside_the_signed_body(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """CREV-223: the sites must be covered by the HMAC, not appended after it."""
    secret = "test-hmac-secret"
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.setenv(comment_signature.SECRET_ENV, secret)
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="90121111-1111-4111-8111-111111111111")

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[
                _suppressed(
                    canonical_id=canonical["id"],
                    file_path="src/loader.py",
                    line_range=[40, 40],
                )
            ],
        )
    )

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert comment_signature.verify_body(comment_body, secret)
    assert "- [`src/loader.py:40`](" in comment_signature.canonical_unsigned(
        comment_body
    )


def test_inherited_occurrences_field_is_discarded(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Upstream stages pass extra fields through; this stage owns `occurrences`.

    A malformed inherited value would take down posting for the whole PR.
    """
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="abcd1111-1111-4111-8111-111111111111")
    canonical["occurrences"] = ["not-a-site", {"nope": True}]

    code, summary = _run(_common_args(tmp_path, findings=[canonical], filtered=[]))

    assert code == 0
    assert summary["posted_inline"] == 1
    assert "This also applies at" not in _first_comment_body(requests)


def test_occurrence_sites_are_not_interactive_task_items(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Sites render as plain bullets, never `- [ ]` task-list items.

    Ticking a box rewrites the comment body and invalidates its HMAC
    (CREV-223), which force-withholds approval and re-posts the finding.
    """
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="7ac01111-1111-4111-8111-111111111111")

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[
                _suppressed(
                    canonical_id=canonical["id"],
                    file_path="src/loader.py",
                    line_range=[40, 40],
                )
            ],
        )
    )

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert "- [`src/loader.py:40`](" in comment_body
    assert "- [ ]" not in comment_body
    assert "- [x]" not in comment_body


def test_non_utf8_filtered_artifact_still_posts(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Non-UTF-8 bytes raise UnicodeDecodeError — a ValueError, not an OSError.

    Naming only OSError/JSONDecodeError let it reach `main`'s handler and abort
    every comment on the PR, turning fail-open into fail-shut.
    """
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="7bc01111-1111-4111-8111-111111111111")
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    filtered_path.parent.mkdir(parents=True, exist_ok=True)
    filtered_path.write_bytes(b'{"findings": [{"file_path": "\xff\xfe.py"}]}')
    args = _common_args(tmp_path, findings=[canonical])
    args.extend(["--filtered-findings", str(filtered_path)])

    code, summary = _run(args)

    assert code == 0
    assert summary["posted_inline"] == 1
    assert "This also applies at" not in _first_comment_body(requests)


def test_occurrence_links_use_owner_and_escape_the_path(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Links use `--owner` and URL-encode the path, so `#` cannot start the anchor."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    canonical = _finding(id="7cc01111-1111-4111-8111-111111111111")
    args = _common_args(
        tmp_path,
        findings=[canonical],
        head_sha="0123456789abcdef",
        filtered=[
            _suppressed(
                canonical_id=canonical["id"],
                file_path="docs/C# notes.md",
                line_range=[3, 5],
            )
        ],
    )
    args.extend(["--owner", "Acme"])

    code, _ = _run(args)

    assert code == 0
    assert (
        "- [`docs/C# notes.md:3-5`]("
        "https://github.com/Acme/backend/blob/0123456789abcdef/"
        "docs/C%23%20notes.md#L3-L5)"
    ) in _first_comment_body(requests)


# --- finding-type badges ----------------------------------------------------


def _finding_types_arg(tmp_path: Path, picks: dict[str, str]) -> list[str]:
    path = tmp_path / "finding_types" / "finding_types.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(
            {
                "findings": [
                    {"id": finding_id, "choices": {"finding_type": finding_type}}
                    for finding_id, finding_type in picks.items()
                ]
            }
        ),
        encoding="utf-8",
    )
    return ["--finding-types", str(path)]


def test_comment_body_puts_the_finding_type_badge_first_on_the_badge_row(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    labeled = _finding(id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", severity=0.5)
    other = _finding(id="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", severity=0.5)
    unlabeled = _finding(id="cccccccc-cccc-4ccc-8ccc-cccccccccccc", severity=0.5)
    # A type that arrives on the finding itself is never trusted.
    unlabeled["finding_type"] = "edge_case"

    args = _common_args(tmp_path, findings=[labeled, other, unlabeled])
    args += _finding_types_arg(
        tmp_path, {labeled["id"]: "mismatch", other["id"]: "other"}
    )
    code, _ = _run(args)

    assert code == 0
    comments = json.loads(requests[0].data.decode("utf-8"))["comments"]  # type: ignore[union-attr]
    bodies = [comment["body"] for comment in comments]
    priority_badge = _badges("P2")
    skill_badge = _badges(labeled["skill_id"])
    typed_badge = finding_types.render_priority_badge(2, "mismatch")
    assert 'alt="P2: Mismatch"' in typed_badge
    assert bodies[0].startswith(f"{typed_badge} {skill_badge}\n\n> [!WARNING]\n")
    for body in bodies[1:]:
        assert body.startswith(f"{priority_badge} {skill_badge}\n\n> [!WARNING]\n")


@pytest.mark.parametrize("artifact", [None, "missing", "malformed"])
def test_comments_post_without_a_type_badge_when_types_are_unavailable(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, artifact: str | None
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="dddddddd-dddd-4ddd-8ddd-dddddddddddd", severity=0.5)
    args = _common_args(tmp_path, findings=[finding])
    if artifact == "missing":
        args += ["--finding-types", str(tmp_path / "finding_types" / "nope.json")]
    elif artifact == "malformed":
        bad = tmp_path / "finding_types.json"
        bad.write_text("not json", encoding="utf-8")
        args += ["--finding-types", str(bad)]

    code, summary = _run(args)

    assert code == 0
    assert summary["posted_inline"] == 1
    body = json.loads(requests[0].data.decode("utf-8"))["comments"][0]["body"]  # type: ignore[union-attr]
    assert body.startswith(_badges("P2", finding["skill_id"]) + "\n\n> [!WARNING]\n")


def test_p3_structured_finding_has_no_alert_and_a_bold_problem() -> None:
    finding = _structured_finding(severity=0.25)

    body = post_github_comments._format_finding(finding)

    assert "[!" not in body
    assert body.startswith("**Problem:** **Retries stop after the token expires.**")


# --- low-confidence badge ---------------------------------------------------


def test_low_confidence_badge_ends_the_badge_row(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(
        id="eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", severity=0.5, confidence=0.2
    )
    args = _common_args(tmp_path, findings=[finding])
    args += _finding_types_arg(tmp_path, {finding["id"]: "edge_case"})

    code, _ = _run(args)

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))["comments"][0]["body"]  # type: ignore[union-attr]
    row = " ".join(
        [
            finding_types.render_priority_badge(2, "edge_case"),
            _badges(finding["skill_id"]),
            finding_types.render_low_confidence_badge(0.2),
        ]
    )
    assert body.startswith(f"{row}\n\n> [!WARNING]\n")
    assert body.count("<picture>") == 3


@pytest.mark.parametrize("confidence", [0.3, 0.6, None, "0.2"])
def test_no_low_confidence_badge_at_or_above_the_threshold_or_without_a_number(
    confidence: Any,
) -> None:
    finding = _structured_finding()
    if confidence is not None:
        finding["confidence"] = confidence

    body = post_github_comments._format_comment_body(finding)

    assert body.startswith(_badges("P2", "languages-python") + "\n\n> [!WARNING]\n")
    assert "low-confidence" not in body


def test_low_confidence_badge_on_a_p3_finding_without_an_alert() -> None:
    body = post_github_comments._format_comment_body(
        _structured_finding(severity=0.25, confidence=0.2)
    )

    row = _badges("P3", "languages-python")
    row += " " + finding_types.render_low_confidence_badge(0.2)
    assert body.startswith(
        f"{row}\n\n**Problem:** **Retries stop after the token expires.**\n"
    )


class _SvgProbeResponse:
    status = 200
    headers = {"Content-Type": "image/svg+xml"}

    def __enter__(self) -> "_SvgProbeResponse":
        return self

    def __exit__(self, *_args: object) -> None:
        return None


def _install_badge_probe(monkeypatch: pytest.MonkeyPatch, *, passes: bool) -> list[str]:
    """Answer the pr-bot badge probe and record the URLs it was sent to."""
    probed: list[str] = []

    class _Opener:
        def open(self, request: urllib.request.Request, timeout: float) -> object:
            probed.append(request.full_url)
            if not passes:
                raise urllib.error.URLError("timed out")
            return _SvgProbeResponse()

    monkeypatch.setattr(finding_types, "_probe_opener", _Opener)
    return probed


def _pr_bot_row(base_url: str) -> str:
    """The badge row of a P2 `mismatch` finding from `review-logic-correctness`."""
    return " ".join(
        [
            finding_types.render_priority_badge(2, pr_bot_base_url=base_url),
            finding_types.render_finding_type_badge(
                "mismatch", pr_bot_base_url=base_url
            ),
            finding_types.render_badge(
                "review-logic-correctness", pr_bot_base_url=base_url
            ),
        ]
    )


def _shields_row() -> str:
    return " ".join(
        [
            finding_types.render_priority_badge(2, "mismatch"),
            finding_types.render_badge("review-logic-correctness"),
        ]
    )


def _run_typed_finding(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, *extra: str
) -> tuple[list[urllib.request.Request], str]:
    """Post one P2 `mismatch` finding and return the requests and comment body."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    finding = _finding(id="12121212-1212-4212-8212-121212121212", severity=0.5)
    args = _common_args(tmp_path, findings=[finding])
    args += _finding_types_arg(tmp_path, {finding["id"]: "mismatch"})
    code, summary = _run(args + list(extra))
    assert code == 0
    assert summary["posted_inline"] == 1
    body = json.loads(requests[0].data.decode("utf-8"))["comments"][0]["body"]  # type: ignore[union-attr]
    return requests, body


def test_badges_come_from_pr_bot_when_its_probe_passes(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    probed = _install_badge_probe(monkeypatch, passes=True)

    requests, body = _run_typed_finding(tmp_path, monkeypatch)

    base = finding_types.DEFAULT_PR_BOT_BASE_URL
    assert probed == [f"{base}/badge/v1/neutral/probe.light.svg"]
    assert all(r.full_url.startswith("https://api.github.com/") for r in requests)
    row = body.split("\n\n", 1)[0]
    assert row == _pr_bot_row(base)
    for tone, label in [
        ("warning", "P2"),
        ("info", "Mismatch"),
        ("neutral", "review-logic-correctness"),
    ]:
        for theme in ("light", "dark"):
            assert f"{base}/badge/v1/{tone}/{label}.{theme}.svg" in row
    assert "img.shields.io" not in row


def test_badges_stay_on_shields_when_the_probe_fails(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, caplog: pytest.LogCaptureFixture
) -> None:
    probed = _install_badge_probe(monkeypatch, passes=False)

    with caplog.at_level("WARNING", logger=finding_types.__name__):
        _, body = _run_typed_finding(tmp_path, monkeypatch)

    assert len(probed) == 1
    assert body.startswith(_shields_row() + "\n\n> [!WARNING]\n")
    probe_lines = [r for r in caplog.records if "badge probe" in r.getMessage()]
    assert len(probe_lines) == 1


@pytest.mark.parametrize("base_url", ["pr-bot.faire.team", "https://", "not a url"])
def test_badges_stay_on_shields_when_the_pr_bot_base_url_is_malformed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, base_url: str
) -> None:
    _, body = _run_typed_finding(tmp_path, monkeypatch, "--pr-bot-base-url", base_url)

    assert body.startswith(_shields_row() + "\n\n> [!WARNING]\n")


def test_badge_source_shields_skips_the_probe(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    probed = _install_badge_probe(monkeypatch, passes=True)

    _, body = _run_typed_finding(tmp_path, monkeypatch, "--badge-source", "shields")

    assert probed == []
    assert body.startswith(_shields_row() + "\n\n")


def test_badge_source_pr_bot_skips_the_probe_and_uses_the_given_host(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    probed = _install_badge_probe(monkeypatch, passes=False)

    _, body = _run_typed_finding(
        tmp_path,
        monkeypatch,
        "--badge-source",
        "pr-bot",
        "--pr-bot-base-url",
        "https://pr-bot.staging.example/",
    )

    assert probed == []
    assert body.startswith(_pr_bot_row("https://pr-bot.staging.example") + "\n\n")


def test_badge_host_defaults_to_pr_bot_api_base_url(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.env.example")
    probed = _install_badge_probe(monkeypatch, passes=True)

    _, body = _run_typed_finding(tmp_path, monkeypatch)

    assert probed == ["https://pr-bot.env.example/badge/v1/neutral/probe.light.svg"]
    assert body.startswith(_pr_bot_row("https://pr-bot.env.example") + "\n\n")


def test_no_probe_when_there_is_nothing_to_post(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    _install_recorder(monkeypatch)
    probed = _install_badge_probe(monkeypatch, passes=True)

    code, _ = _run(_common_args(tmp_path, findings=[]))

    assert code == 0
    assert probed == []


def test_badge_source_rejects_unknown_values(tmp_path: Path) -> None:
    with pytest.raises(SystemExit) as exc:
        post_github_comments._parse_args(
            _common_args(tmp_path, findings=[]) + ["--badge-source", "github"]
        )
    assert exc.value.code == 2


def test_pr_bot_low_confidence_badge_ends_the_badge_row(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    base = "https://pr-bot.staging.example"
    finding = _finding(
        id="34343434-3434-4434-8434-343434343434", severity=0.5, confidence=0.2
    )
    args = _common_args(tmp_path, findings=[finding])
    args += _finding_types_arg(tmp_path, {finding["id"]: "mismatch"})
    args += ["--badge-source", "pr-bot", "--pr-bot-base-url", base]

    code, _ = _run(args)

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))["comments"][0]["body"]  # type: ignore[union-attr]
    row = body.split("\n\n", 1)[0]
    assert row == " ".join(
        [
            _pr_bot_row(base),
            finding_types.render_low_confidence_badge(0.2, pr_bot_base_url=base),
        ]
    )
    assert row.count("<picture>") == 4
    for theme in ("light", "dark"):
        assert f"{base}/badge/v1/warning/low-confidence.{theme}.svg" in row
    assert "img.shields.io" not in row


@pytest.mark.parametrize("confidence", [0.3, None, "0.2"])
def test_no_pr_bot_low_confidence_badge_at_or_above_the_threshold(
    confidence: Any,
) -> None:
    base = "https://pr-bot.example"
    finding = _structured_finding()
    if confidence is not None:
        finding["confidence"] = confidence

    body = post_github_comments._format_comment_body(finding, badge_base_url=base)

    assert "low-confidence" not in body
    assert body.split("\n\n", 1)[0].count("<picture>") == 2


def test_left_side_finding_posts_on_deleted_lines() -> None:
    """A deleted-line finding anchors on GitHub's red (`LEFT`) side."""
    finding = {
        **_finding(id="33333333-3333-4333-8333-333333333333", line_range=[101, 102]),
        "side": "LEFT",
    }

    payload = post_github_comments._review_comment_payload(finding)

    assert payload["side"] == "LEFT"
    assert payload["start_side"] == "LEFT"
    assert payload["line"] == 102
    assert payload["start_line"] == 101


def test_left_side_finding_is_not_an_occurrence_site() -> None:
    """Head-commit blob links cannot show deleted lines."""
    finding = {
        **_finding(id="44444444-4444-4444-8444-444444444444"),
        "side": "LEFT",
    }

    assert post_github_comments._occurrence_site(finding) is None
    assert post_github_comments._occurrence_site(
        _finding(id="55555555-5555-4555-8555-555555555555")
    ) == ("src/app.py", 12, 14)


# --- skill badge link and acceptance rate -------------------------------------


def test_skill_badge_links_to_its_skill_and_shows_its_rate(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    repo_root = tmp_path / "checkout"
    skill_md = (
        repo_root / ".agents" / "skills" / "review-logic-correctness" / "SKILL.md"
    )
    skill_md.parent.mkdir(parents=True)
    skill_md.write_text("---\nname: review-logic-correctness\n---\n", encoding="utf-8")
    monkeypatch.chdir(repo_root)
    health = tmp_path / "skill_health.json"
    health.write_text(
        json.dumps(
            {
                "generated_at": datetime.now(timezone.utc).isoformat(),
                "skills": {"review-logic-correctness": {"judged": 20, "accepted": 11}},
            }
        ),
        encoding="utf-8",
    )
    finding = _finding(id="abababab-abab-4bab-8bab-abababababab", severity=0.5)
    finding["skill_url"] = "https://evil.example"
    args = _common_args(
        tmp_path,
        findings=[finding],
        skills=[
            {
                "id": "review-logic-correctness",
                "path": ".agents/skills/review-logic-correctness/SKILL.md",
            }
        ],
    )

    code, _ = _run([*args, "--skill-health", str(health)])

    assert code == 0
    body = json.loads(requests[0].data.decode("utf-8"))["comments"][0]["body"]  # type: ignore[union-attr]
    row = body.split("\n\n", 1)[0]
    assert row == " ".join(
        [
            _badges("P2"),
            skill_health.render_skill_badge(
                "review-logic-correctness",
                href=(
                    "https://github.com/Faire/backend/blob/HEAD/"
                    ".agents/skills/review-logic-correctness/SKILL.md"
                ),
                health={"accepted": 11, "judged": 20},
            ),
        ]
    )
    assert "55%25%20acted%20on-a5ec51" in row
    assert "evil.example" not in body


def test_findings_cannot_bring_their_own_skill_link_or_rate() -> None:
    finding = {
        "skill_id": "s",
        "skill_url": "https://evil.example",
        "skill_health": {"accepted": 10, "judged": 10},
    }

    post_github_comments._attach_skill_badges([finding], skill_urls={}, health={})

    assert finding == {"skill_id": "s"}


def test_skill_doc_url_links_a_shared_eng_skill_to_shared_eng(tmp_path: Path) -> None:
    shared_eng = tmp_path / "shared-eng"
    skill_md = shared_eng / "skills" / "languages-python" / "SKILL.md"
    skill_md.parent.mkdir(parents=True)
    skill_md.write_text("x", encoding="utf-8")
    repo_root = tmp_path / "backend"
    (repo_root / ".agents" / "skills").mkdir(parents=True)
    (repo_root / ".agents" / "skills" / "languages-python").symlink_to(skill_md.parent)

    url = post_github_comments._skill_doc_url(
        ".agents/skills/languages-python/SKILL.md",
        owner="Faire",
        repo="backend",
        repo_root=repo_root,
        shared_eng_root=shared_eng,
    )

    assert url == (
        "https://github.com/Faire/shared-eng/blob/main/"
        "skills/languages-python/SKILL.md"
    )


@pytest.mark.parametrize(
    "skill_path", [".agents/skills/missing/SKILL.md", "../outside/SKILL.md"]
)
def test_skill_doc_url_is_none_without_a_file_in_either_repo(
    tmp_path: Path, skill_path: str
) -> None:
    outside = tmp_path / "outside" / "SKILL.md"
    outside.parent.mkdir()
    outside.write_text("x", encoding="utf-8")
    repo_root = tmp_path / "backend"
    repo_root.mkdir()

    assert (
        post_github_comments._skill_doc_url(
            skill_path,
            owner="Faire",
            repo="backend",
            repo_root=repo_root,
            shared_eng_root=None,
        )
        is None
    )


# ----- shadow enforcement (VALI-832) -------------------------------------------


def test_shadow_skill_findings_are_not_posted(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A `shadow` skill's findings stay off the PR; gate findings still post."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    gate = _finding(id="11111111-1111-4111-8111-111111111111", skill_id="gate-review")
    shadow = _finding(
        id="22222222-2222-4222-8222-222222222222",
        skill_id="ns/shadow-review",
        description="SHADOW ONLY",
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[gate, shadow],
            skills=[
                {"id": "gate-review", "enforcement": "gate"},
                {"id": "ns/shadow-review", "enforcement": "shadow"},
            ],
        )
    )

    assert code == 0
    assert summary["posted_inline"] == 1
    body = json.loads(requests[0].data.decode("utf-8"))  # type: ignore[union-attr]
    assert len(body["comments"]) == 1
    assert "SHADOW ONLY" not in json.dumps(body)


def test_only_shadow_findings_posts_nothing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)
    shadow = _finding(
        id="44444444-4444-4444-8444-444444444444", skill_id="shadow-review"
    )

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[shadow],
            skills=[{"id": "shadow-review", "enforcement": "shadow"}],
        )
    )

    assert code == 0
    assert requests == []
    assert summary["posted_inline"] == 0
    assert summary["skipped"] is False


def test_shadow_findings_post_without_manifest(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Fail-open: without a manifest no skill is known to be shadow."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    requests = _install_recorder(monkeypatch)

    code, summary = _run(
        _common_args(
            tmp_path,
            findings=[
                _finding(
                    id="44444444-4444-4444-8444-444444444444", skill_id="shadow-review"
                )
            ],
        )
    )

    assert code == 0
    assert summary["posted_inline"] == 1
    assert requests


def test_occurrence_list_leaves_out_shadow_sibling_sites(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A gate comment never lists a site only a shadow reviewer flagged."""
    monkeypatch.setenv("GH_TOKEN", "ghs_test")
    monkeypatch.delenv("GITHUB_REPOSITORY_OWNER", raising=False)
    requests = _install_recorder(monkeypatch)
    canonical = _finding(
        id="11111111-1111-4111-8111-111111111111", skill_id="gate-review"
    )
    gate_sibling = _suppressed(
        canonical_id=canonical["id"],
        file_path="src/loader.py",
        line_range=[40, 40],
        id="22222222-2222-4222-8222-222222222222",
    )
    gate_sibling["skill_id"] = "gate-review"
    shadow_sibling = _suppressed(
        canonical_id=canonical["id"],
        file_path="src/shadow_only.py",
        line_range=[7, 7],
        id="33333333-3333-4333-8333-333333333333",
    )
    shadow_sibling["skill_id"] = "shadow-review"

    code, _ = _run(
        _common_args(
            tmp_path,
            findings=[canonical],
            filtered=[gate_sibling, shadow_sibling],
            skills=[
                {"id": "gate-review", "enforcement": "gate"},
                {"id": "shadow-review", "enforcement": "shadow"},
            ],
        )
    )

    assert code == 0
    comment_body = _first_comment_body(requests)
    assert "src/loader.py:40" in comment_body
    assert "shadow_only.py" not in comment_body
