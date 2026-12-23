"""Tests for render_buildkite_annotation.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import render_buildkite_annotation as rba


def _finding(
    severity: float = 0.8, *, grading_outcome: str | None = None
) -> dict[str, Any]:
    finding: dict[str, Any] = {
        "id": "aaaaaaaa-1111-4111-8111-aaaaaaaaaaaa",
        "file_path": "a.py",
        "line_range": [1, 1],
        "description": "some issue",
        "confidence": 0.9,
        "severity": severity,
    }
    if grading_outcome is not None:
        finding["grading_outcome"] = grading_outcome
    return finding


def _write_findings(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"findings": findings}) + "\n", encoding="utf-8")


def _write_comments(path: Path, comments: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"comments": comments}) + "\n", encoding="utf-8")


def _write_summaries(path: Path, summaries: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"summaries": summaries}) + "\n", encoding="utf-8")


# --------- style resolution ---------


def test_style_success_when_clean() -> None:
    assert rba._pick_style(execute_status=0, surviving=[], unresolved=[]) == "success"


def test_style_warning_when_surviving_findings() -> None:
    assert (
        rba._pick_style(execute_status=0, surviving=[_finding()], unresolved=[])
        == "warning"
    )


def test_style_warning_when_withheld() -> None:
    assert (
        rba._pick_style(execute_status=0, surviving=[], unresolved=[{"comment_id": 1}])
        == "warning"
    )


def test_style_error_when_execute_failed() -> None:
    assert rba._pick_style(execute_status=1, surviving=[], unresolved=[]) == "error"


def test_style_error_when_surviving_unreadable() -> None:
    assert rba._pick_style(execute_status=0, surviving=None, unresolved=[]) == "error"


# --------- body rendering ---------


def _render(**kwargs: Any) -> str:
    defaults: dict[str, Any] = {
        "surviving": [],
        "filtered": [],
        "unresolved": [],
        "summaries": [],
        "mode": "shadow",
        "owner": "Faire",
        "repo": "backend",
        "pr_number": 123,
        "skill_ids": [],
    }
    defaults.update(kwargs)
    return rba.render_buildkite_annotation(**defaults)


def test_clean_shadow_body_does_not_assert_approval() -> None:
    # In shadow the check_unresolved_comments gate does not run, so the annotation
    # must not claim "would approve" — it reports the diff outcome only.
    body = _render(mode="shadow")
    assert "[backend PR #123](https://github.com/Faire/backend/pull/123)" in body
    assert "`mode: shadow`" in body
    assert "**Skills:** none" in body
    assert "**Findings:** 0" in body
    assert "**Suppressed:** 0 finding(s)" in body
    assert (
        "✅ No findings on the reviewed diff (approval decided in production/swarm)."
        in body
    )
    assert "Would approve" not in body


def test_clean_production_body_approved() -> None:
    body = _render(mode="production")
    assert "**Findings:** 0" in body
    assert "✅ Approved — no findings and no unresolved existing comments." in body


def test_findings_body_shows_severity_tally_and_verdict_production() -> None:
    body = _render(
        mode="production",
        surviving=[
            _finding(severity=1.0),
            _finding(severity=0.5),
            _finding(severity=0.5),
        ],
    )
    assert "**Findings:** 3 — ❗1 🟠2" in body
    assert "💬 Posted 3 inline comment(s); not approving." in body


def test_findings_body_shadow_would_post() -> None:
    body = _render(mode="shadow", surviving=[_finding()])
    assert (
        "💬 Would post 1 inline comment(s) (dry run — not sent to GitHub); "
        "not approving." in body
    )


def test_findings_body_swarm_routes_to_fix_task() -> None:
    # swarm queues a Samurai/Cursor task (post_swarm_task); it does not post
    # inline comments in the normal path, so the verdict must not say "Posted".
    body = _render(mode="swarm", surviving=[_finding(), _finding()])
    assert "🛠️ Routed 2 finding(s) to a Samurai/Cursor fix task; not approving." in body
    assert "inline comment" not in body


def test_suppressed_breakdown_by_reason() -> None:
    body = _render(
        filtered=[
            _finding(grading_outcome="filtered_threshold"),
            _finding(grading_outcome="filtered_grader"),
            _finding(grading_outcome="filtered_grader"),
            _finding(grading_outcome="conflict_suppressed"),
        ],
    )
    assert "**Suppressed:** 4 finding(s) (1 threshold, 2 grader, 1 conflict)" in body


def test_suppressed_no_breakdown_when_no_outcomes() -> None:
    body = _render(filtered=[_finding(), _finding()])
    assert "**Suppressed:** 2 finding(s)\n" in body + "\n"
    assert "finding(s) (" not in body


def test_withhold_verdict_production() -> None:
    body = _render(
        mode="production",
        surviving=[],
        unresolved=[{"comment_id": 7}, {"comment_id": 8}],
    )
    assert "🚫 Withholding approval — 2 unresolved existing comment(s)." in body


def test_withhold_verdict_swarm() -> None:
    body = _render(mode="swarm", surviving=[], unresolved=[{"comment_id": 7}])
    assert "🚫 Withholding approval — 1 unresolved existing comment(s)." in body


def test_shadow_ignores_unresolved_gate() -> None:
    # The unresolved gate never runs in shadow, so even a (hypothetical) non-empty
    # unresolved list must not flip the verdict to withhold — approval isn't
    # asserted in shadow at all.
    body = _render(mode="shadow", surviving=[], unresolved=[{"comment_id": 7}])
    assert (
        "✅ No findings on the reviewed diff (approval decided in production/swarm)."
        in body
    )
    assert "Withholding" not in body


def test_summaries_count_line_when_present() -> None:
    body = _render(summaries=[{"skill_id": "s", "summary": "x"}])
    assert "**Summaries:** 1 top-level comment(s)" in body


def test_no_summaries_line_when_absent() -> None:
    body = _render(summaries=[])
    assert "Summaries:" not in body


def test_skills_line_lists_ids_with_count() -> None:
    body = _render(skill_ids=["secret-review", "review-logic-correctness"])
    assert "- **Skills:** (2)" in body
    assert "  - `review-logic-correctness`" in body
    assert "  - `secret-review`" in body
    # Alphabetically ordered sub-bullets.
    assert body.index("`review-logic-correctness`") < body.index("`secret-review`")


def test_skills_line_none_when_empty() -> None:
    body = _render(skill_ids=[])
    assert "**Skills:** none" in body
    assert "  - `" not in body


def test_skills_line_appears_before_findings() -> None:
    body = _render(skill_ids=["languages-python"], surviving=[_finding()])
    skills_idx = body.index("**Skills:**")
    findings_idx = body.index("**Findings:**")
    assert skills_idx < findings_idx
    assert "  - `languages-python`" in body


def test_failure_body_when_execute_status_nonzero() -> None:
    body = _render(mode="shadow", surviving=None, execute_status=1)
    assert "did not complete" in body
    assert "mode: `shadow`" in body


def test_failure_body_when_surviving_none() -> None:
    body = _render(mode="production", surviving=None, execute_status=0)
    assert "did not complete" in body


# --------- same-head skip vs pipeline failure ---------


def test_same_head_skip_body_is_not_a_failure() -> None:
    body = _render(
        mode="production",
        surviving=None,
        execute_status=0,
        same_head_skip={"head_sha": "bbb222cccc44dddd", "reemitted": False},
    )
    assert "already reviewed" in body
    assert "did not complete" not in body
    assert "`bbb222cccc44`" in body
    assert "no models were called" in body
    assert "reply to a review comment" in body


def test_same_head_reemission_body_says_it_reposted() -> None:
    body = _render(
        mode="production",
        surviving=None,
        execute_status=0,
        same_head_skip={"head_sha": "bbb222", "reemitted": True},
    )
    assert "already reviewed" in body
    assert "Re-posted that review" in body


def test_same_head_skip_without_sha_still_renders() -> None:
    body = _render(
        mode="production",
        surviving=None,
        execute_status=0,
        same_head_skip={"head_sha": "", "reemitted": False},
    )
    assert "already reviewed" in body
    assert "This head was already reviewed." in body


def test_execute_failure_outranks_same_head_skip() -> None:
    """A nonzero exit is a real failure even if the summary says already reviewed."""
    body = _render(
        mode="production",
        surviving=None,
        execute_status=1,
        same_head_skip={"head_sha": "bbb222", "reemitted": False},
    )
    assert "did not complete" in body


def test_same_head_skip_style_is_success() -> None:
    assert (
        rba._pick_style(
            execute_status=0,
            surviving=None,
            unresolved=[],
            same_head_skip={"head_sha": "bbb222", "reemitted": False},
        )
        == "success"
    )
    assert rba._pick_style(execute_status=0, surviving=None, unresolved=[]) == "error"
    assert (
        rba._pick_style(
            execute_status=1,
            surviving=None,
            unresolved=[],
            same_head_skip={"head_sha": "bbb222", "reemitted": False},
        )
        == "error"
    )


def test_load_same_head_skip_reads_summary(tmp_path: Path) -> None:
    path = tmp_path / "pr_summary.json"
    path.write_text(
        json.dumps(
            {
                "head_sha": "bbb222",
                "already_reviewed": True,
                "needs_reemission": True,
            }
        ),
        encoding="utf-8",
    )
    assert rba.load_same_head_skip(path) == {
        "head_sha": "bbb222",
        "reemitted": True,
    }


def test_load_same_head_skip_none_when_not_already_reviewed(tmp_path: Path) -> None:
    path = tmp_path / "pr_summary.json"
    path.write_text(
        json.dumps({"head_sha": "bbb222", "already_reviewed": False}),
        encoding="utf-8",
    )
    assert rba.load_same_head_skip(path) is None


def test_load_same_head_skip_tolerates_missing_and_malformed(tmp_path: Path) -> None:
    assert rba.load_same_head_skip(None) is None
    assert rba.load_same_head_skip(tmp_path / "nope.json") is None
    bad = tmp_path / "bad.json"
    bad.write_text("{not json", encoding="utf-8")
    assert rba.load_same_head_skip(bad) is None
    array_root = tmp_path / "array.json"
    array_root.write_text("[]", encoding="utf-8")
    assert rba.load_same_head_skip(array_root) is None


def test_main_discovers_pr_summary_and_reports_same_head_skip(tmp_path: Path) -> None:
    """The real same-head layout: pr_summary.json sibling to conflict/, and no
    conflict artifacts at all because the review chain never ran."""
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    (tmp_path / "pr_summary.json").write_text(
        json.dumps(
            {
                "head_sha": "bbb222cccc44dddd",
                "already_reviewed": True,
                "needs_reemission": False,
            }
        ),
        encoding="utf-8",
    )

    code, summary, out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="production",
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "success"
    assert summary["same_head_skip"] is True
    assert summary["would_approve"] is False
    assert summary["withheld"] is False
    body = out.read_text(encoding="utf-8")
    assert "already reviewed" in body
    assert "did not complete" not in body


# --------- pure-rebase skip vs pipeline failure ---------

_REBASE_SKIP = {"head_sha": "bbb222cccc44dddd", "reviewed_sha": "aaa111bbbb33cccc"}


def test_rebase_skip_body_is_not_a_failure() -> None:
    body = _render(
        mode="production",
        surviving=None,
        execute_status=0,
        rebase_skip=_REBASE_SKIP,
    )
    assert "pure rebase of a reviewed commit" in body
    assert "did not complete" not in body
    assert "`bbb222cccc44`" in body
    assert "`aaa111bbbb33`" in body
    assert "no models were called" in body
    assert "`/review`" in body


def test_rebase_skip_without_shas_still_renders() -> None:
    body = _render(
        mode="swarm",
        surviving=None,
        rebase_skip={"head_sha": "", "reviewed_sha": ""},
    )
    assert "This head has exactly the changes reviewed at the last reviewed" in body


def test_rebase_skip_style_is_success_only_when_the_run_completed() -> None:
    assert (
        rba._pick_style(
            execute_status=0, surviving=None, unresolved=[], rebase_skip=_REBASE_SKIP
        )
        == "success"
    )
    assert (
        rba._pick_style(
            execute_status=1, surviving=None, unresolved=[], rebase_skip=_REBASE_SKIP
        )
        == "error"
    )
    assert (
        _render(
            mode="production",
            surviving=None,
            execute_status=1,
            rebase_skip=_REBASE_SKIP,
        ).count("did not complete")
        == 1
    )


def _write_pr_summary(path: Path, **fields: Any) -> Path:
    path.write_text(json.dumps({"head_sha": "bbb222", **fields}), encoding="utf-8")
    return path


def test_load_rebase_skip_reads_summary(tmp_path: Path) -> None:
    path = _write_pr_summary(
        tmp_path / "pr_summary.json",
        already_reviewed=False,
        rebase_of_reviewed=True,
        rebase_of_reviewed_sha="aaa111",
    )
    assert rba.load_rebase_skip(path) == {
        "head_sha": "bbb222",
        "reviewed_sha": "aaa111",
    }
    assert rba.load_same_head_skip(path) is None


def test_load_rebase_skip_none_unless_rebase_of_reviewed(tmp_path: Path) -> None:
    not_proven = _write_pr_summary(
        tmp_path / "not_proven.json", already_reviewed=False, rebase_of_reviewed=False
    )
    same_head = _write_pr_summary(
        tmp_path / "same_head.json", already_reviewed=True, rebase_of_reviewed=True
    )
    assert rba.load_rebase_skip(not_proven) is None
    assert rba.load_rebase_skip(same_head) is None
    assert rba.load_rebase_skip(None) is None
    assert rba.load_rebase_skip(tmp_path / "nope.json") is None


def test_main_reports_a_rebase_skip_without_model_outputs(tmp_path: Path) -> None:
    """The real pure-rebase layout: pr_summary.json sibling to conflict/, and
    no conflict artifacts or operations because no model ran."""
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_pr_summary(
        tmp_path / "pr_summary.json",
        already_reviewed=False,
        needs_reemission=False,
        rebase_of_reviewed=True,
        rebase_of_reviewed_sha="aaa111",
    )

    code, summary, out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="production",
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "success"
    assert summary["rebase_skip"] is True
    assert summary["same_head_skip"] is False
    assert summary["would_approve"] is False
    assert summary["withheld"] is False
    body = out.read_text(encoding="utf-8")
    assert "pure rebase of a reviewed commit" in body
    assert "did not complete" not in body


def test_main_failed_run_stays_error_without_rebase_proof(tmp_path: Path) -> None:
    """Missing model outputs are still a failure when the head was not proven
    a pure rebase, or when execute-profile exited nonzero."""
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    summary_path = _write_pr_summary(
        tmp_path / "pr_summary.json", already_reviewed=False, rebase_of_reviewed=False
    )
    args = [
        "--surviving-findings",
        str(surviving),
        "--filtered-findings",
        str(filtered),
    ]

    _code, summary, out, style_out = _run_main(tmp_path, args, mode="production")
    assert style_out.read_text(encoding="utf-8") == "error"
    assert summary["rebase_skip"] is False
    assert "did not complete" in out.read_text(encoding="utf-8")

    _write_pr_summary(
        summary_path,
        already_reviewed=False,
        rebase_of_reviewed=True,
        rebase_of_reviewed_sha="aaa111",
    )
    _code, _summary, out, style_out = _run_main(
        tmp_path, [*args, "--execute-status", "1"], mode="production"
    )
    assert style_out.read_text(encoding="utf-8") == "error"
    assert "did not complete" in out.read_text(encoding="utf-8")


# --------- skill loading / discovery ---------


def _write_skills(
    path: Path, skills: list[dict[str, Any]], *, key: str = "merged_skills"
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({key: skills}) + "\n", encoding="utf-8")


def test_load_skill_ids_dedupes_and_skips_malformed(tmp_path: Path) -> None:
    path = tmp_path / "skills.json"
    _write_skills(
        path,
        [
            {"id": "zulu", "path": "skills/zulu/SKILL.md"},
            {"id": "a", "path": "skills/a/SKILL.md"},
            {"id": "a", "path": "skills/a/SKILL.md"},  # dup
            {"id": "  b  ", "path": "skills/b/SKILL.md"},
            {"id": "", "path": "skills/empty/SKILL.md"},
            {"path": "skills/no-id/SKILL.md"},
            "not-a-dict",
        ],
    )
    assert rba._load_skill_ids(path) == ["a", "b", "zulu"]


def test_load_skill_ids_accepts_bare_array(tmp_path: Path) -> None:
    path = tmp_path / "skills.json"
    path.write_text(
        json.dumps([{"id": "x", "path": "skills/x/SKILL.md"}]) + "\n",
        encoding="utf-8",
    )
    assert rba._load_skill_ids(path) == ["x"]


def test_load_skill_ids_missing_file_is_empty(tmp_path: Path) -> None:
    assert rba._load_skill_ids(tmp_path / "missing.json") == []
    assert rba._load_skill_ids(None) == []


def test_load_skill_ids_undecodable_bytes_is_empty(tmp_path: Path) -> None:
    path = tmp_path / "skills.json"
    path.write_bytes(b'{"merged_skills": [{"id": "\xff invalid"}]}')
    assert rba._load_skill_ids(path) == []


def test_sanitize_skill_id_strips_controls_and_backticks() -> None:
    assert (
        rba._sanitize_skill_id_for_markdown("evil`\n**Verdict:** ✅")
        == "evil' **Verdict:** ✅"
    )
    assert rba._sanitize_skill_id_for_markdown("  plain-skill  ") == "plain-skill"


def test_skills_lines_escapes_untrusted_ids() -> None:
    lines = rba._skills_lines(["safe", "bad`id\ninject"])
    assert lines[0] == "- **Skills:** (2)"
    assert "  - `bad'id inject`" in lines
    assert "  - `safe`" in lines
    # Raw backtick must not appear inside the rendered code spans.
    joined = "\n".join(lines)
    assert "bad`id" not in joined
    assert "\ninject" not in joined


def test_discover_prefers_with_review_sets_over_merged(tmp_path: Path) -> None:
    run_dir = tmp_path / "run"
    conflict = run_dir / "conflict"
    surviving = conflict / "surviving_findings.json"
    surviving.parent.mkdir(parents=True)
    surviving.write_text("{}\n", encoding="utf-8")

    preferred = run_dir / "selected_skills_with_review_sets.json"
    fallback = run_dir / "selected_skills_merged.json"
    _write_skills(preferred, [{"id": "scoped", "path": "s"}])
    _write_skills(fallback, [{"id": "merged", "path": "m"}])

    assert rba._discover_selected_skills_path(surviving) == preferred


def test_discover_falls_back_to_merged(tmp_path: Path) -> None:
    run_dir = tmp_path / "run"
    surviving = run_dir / "conflict" / "surviving_findings.json"
    surviving.parent.mkdir(parents=True)
    surviving.write_text("{}\n", encoding="utf-8")
    fallback = run_dir / "selected_skills_merged.json"
    _write_skills(fallback, [{"id": "merged", "path": "m"}])

    assert rba._discover_selected_skills_path(surviving) == fallback


def test_discover_returns_none_when_absent(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    surviving.parent.mkdir(parents=True)
    surviving.write_text("{}\n", encoding="utf-8")
    assert rba._discover_selected_skills_path(surviving) is None


# --------- main() end-to-end ---------


def _run_main(
    tmp_path: Path, extra_args: list[str], mode: str = "shadow"
) -> tuple[int, dict[str, Any], Path, Path]:
    out = tmp_path / "annotation.md"
    style_out = tmp_path / "annotation.style"
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = rba.main(
            [
                "--out",
                str(out),
                "--style-out",
                str(style_out),
                "--mode",
                mode,
                "--repo",
                "backend",
                "--pr-number",
                "123",
                *extra_args,
            ]
        )
    summary = json.loads(buf.getvalue())
    return code, summary, out, style_out


def test_main_clean_production_writes_body_style_and_summary(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])

    code, summary, out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="production",
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "success"
    assert out.exists()
    assert summary == {
        "annotation_path": str(out),
        "style": "success",
        "surviving_count": 0,
        "filtered_count": 0,
        "skill_ids": [],
        "skill_count": 0,
        "would_approve": True,
        "withheld": False,
        "same_head_skip": False,
        "rebase_skip": False,
    }


def test_main_clean_shadow_does_not_assert_approval(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])

    code, summary, _out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="shadow",
    )

    assert code == 0
    # Clean diff → success, but shadow never ran the approval gate, so we don't
    # assert an approval decision.
    assert style_out.read_text(encoding="utf-8") == "success"
    assert summary["would_approve"] is False
    assert summary["withheld"] is False


def test_main_with_findings_is_warning(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [_finding()])
    _write_findings(filtered, [_finding(grading_outcome="filtered_dedup")])

    code, summary, _out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "warning"
    assert summary["surviving_count"] == 1
    assert summary["filtered_count"] == 1
    assert summary["would_approve"] is False


def test_main_withheld_summary_flags(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    unresolved = tmp_path / "comments" / "unresolved_comments.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])
    _write_comments(unresolved, [{"comment_id": 1, "url": "u", "reason": "open"}])

    code, summary, _out, style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--unresolved-comments",
            str(unresolved),
        ],
        mode="production",
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "warning"
    assert summary["would_approve"] is False
    assert summary["withheld"] is True


def _write_operations(path: Path, perform_reviews: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"operations": {"perform_reviews": perform_reviews}}) + "\n",
        encoding="utf-8",
    )


def test_main_failed_skill_withholds_approval(tmp_path: Path) -> None:
    """Build 1243: one of three review skills failed, nothing survived, and
    approve_pr withheld approval, so the annotation must not say Approved."""
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    unresolved = tmp_path / "comments" / "unresolved_comments.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])
    _write_comments(unresolved, [])
    _write_operations(
        tmp_path / "operations.json",
        {
            "success": True,
            "iteration_count": 3,
            "successful": 2,
            "failed": 1,
            "iterations": [{"success": True}, {"success": True}, {"success": False}],
        },
    )

    code, summary, out, style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--unresolved-comments",
            str(unresolved),
        ],
        mode="production",
    )

    assert code == 0
    body = out.read_text(encoding="utf-8")
    assert "Approved" not in body
    assert "🚫 Withholding approval — 1 review skill(s) did not finish." in body
    assert style_out.read_text(encoding="utf-8") == "warning"
    assert summary["would_approve"] is False
    assert summary["withheld"] is True


def test_main_missing_operations_keeps_approved_verdict(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])

    code, summary, out, style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="production",
    )

    assert code == 0
    assert "✅ Approved" in out.read_text(encoding="utf-8")
    assert style_out.read_text(encoding="utf-8") == "success"
    assert summary["would_approve"] is True
    assert summary["withheld"] is False


def test_load_failed_skill_count_tolerates_missing_and_malformed(
    tmp_path: Path,
) -> None:
    assert rba.load_failed_skill_count(None) == 0
    assert rba.load_failed_skill_count(tmp_path / "nope.json") == 0
    bad = tmp_path / "bad.json"
    bad.write_text("{not json", encoding="utf-8")
    assert rba.load_failed_skill_count(bad) == 0
    no_step = tmp_path / "no_step.json"
    no_step.write_text(json.dumps({"operations": {}}), encoding="utf-8")
    assert rba.load_failed_skill_count(no_step) == 0
    ok = tmp_path / "operations.json"
    _write_operations(ok, {"failed": 2})
    assert rba.load_failed_skill_count(ok) == 2


def test_shadow_ignores_failed_skills(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])
    _write_operations(tmp_path / "operations.json", {"failed": 1})

    _code, summary, out, _style_out = _run_main(
        tmp_path,
        ["--surviving-findings", str(surviving), "--filtered-findings", str(filtered)],
        mode="shadow",
    )

    assert "approval decided in production/swarm" in out.read_text(encoding="utf-8")
    assert summary["would_approve"] is False
    assert summary["withheld"] is False


def test_main_missing_surviving_file_is_error_but_exit_0(tmp_path: Path) -> None:
    # execute-profile failed before writing artifacts: no conflict/ dir at all.
    missing_surviving = tmp_path / "conflict" / "surviving_findings.json"
    missing_filtered = tmp_path / "conflict" / "filtered_findings.json"

    code, summary, out, style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(missing_surviving),
            "--filtered-findings",
            str(missing_filtered),
            "--execute-status",
            "1",
        ],
    )

    assert code == 0
    assert style_out.read_text(encoding="utf-8") == "error"
    assert "did not complete" in out.read_text(encoding="utf-8")
    assert summary["style"] == "error"
    assert summary["would_approve"] is False
    assert summary["withheld"] is False


def test_main_tolerates_missing_optional_files(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [_finding()])
    _write_findings(filtered, [])

    code, summary, out, _style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--summaries",
            str(tmp_path / "does_not_exist_summaries.json"),
            "--unresolved-comments",
            str(tmp_path / "does_not_exist_comments.json"),
        ],
    )

    assert code == 0
    assert out.exists()
    assert summary["surviving_count"] == 1
    assert summary["skill_ids"] == []
    assert summary["skill_count"] == 0


def test_main_explicit_selected_skills_in_body_and_summary(tmp_path: Path) -> None:
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    skills = tmp_path / "selected_skills_with_review_sets.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])
    _write_skills(
        skills,
        [
            {"id": "review-logic-correctness", "path": "skills/rlc/SKILL.md"},
            {"id": "secret-review", "path": "skills/secret-review/SKILL.md"},
        ],
    )

    code, summary, out, _style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--selected-skills",
            str(skills),
        ],
        mode="production",
    )

    assert code == 0
    body = out.read_text(encoding="utf-8")
    assert "- **Skills:** (2)" in body
    assert "  - `review-logic-correctness`" in body
    assert "  - `secret-review`" in body
    assert body.index("`review-logic-correctness`") < body.index("`secret-review`")
    assert summary["skill_ids"] == ["review-logic-correctness", "secret-review"]
    assert summary["skill_count"] == 2


def test_main_auto_discovers_skills_sibling_of_conflict(tmp_path: Path) -> None:
    # Mimic the real run-dir layout the Buildkite runner points at:
    #   <run>/conflict/surviving_findings.json
    #   <run>/selected_skills_with_review_sets.json
    run_dir = tmp_path / "run"
    surviving = run_dir / "conflict" / "surviving_findings.json"
    filtered = run_dir / "conflict" / "filtered_findings.json"
    _write_findings(surviving, [])
    _write_findings(filtered, [])
    _write_skills(
        run_dir / "selected_skills_with_review_sets.json",
        [{"id": "languages-python", "path": "skills/languages-python/SKILL.md"}],
    )

    code, summary, out, _style_out = _run_main(
        tmp_path,
        [
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            # deliberately omit --selected-skills
        ],
    )

    assert code == 0
    body = out.read_text(encoding="utf-8")
    assert "- **Skills:** (1)" in body
    assert "  - `languages-python`" in body
    assert summary["skill_ids"] == ["languages-python"]
    assert summary["skill_count"] == 1
