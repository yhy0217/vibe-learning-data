"""Tests for render_local_comments.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import pytest
import render_local_comments


def _write_payload(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n", encoding="utf-8"
    )


def _finding(
    file_path: str,
    line_range: tuple[int, int],
    description: str,
    *,
    debug_reason: str | None = None,
    id: str | None = None,
) -> dict[str, Any]:
    finding: dict[str, Any] = {
        "file_path": file_path,
        "line_range": list(line_range),
        "description": description,
        "confidence": 0.9,
        "severity": 0.8,
    }
    if id is not None:
        finding["id"] = id
    if debug_reason is not None:
        finding["debug_reason"] = debug_reason
    return finding


def _render(
    tmp_path: Path,
    surviving_findings: list[dict[str, Any]],
    filtered_findings: list[dict[str, Any]],
) -> str:
    surviving_path = tmp_path / "dedup" / "surviving_findings.json"
    filtered_path = tmp_path / "dedup" / "filtered_findings.json"
    _write_payload(surviving_path, surviving_findings)
    _write_payload(filtered_path, filtered_findings)
    return render_local_comments.render_local_comments(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
    )


def test_groups_and_sorts_comments_by_file_then_line(tmp_path: Path) -> None:
    output = _render(
        tmp_path,
        [
            _finding(
                "b.py", (20, 20), "B issue", id="bbbbbbbb-1111-4111-8111-bbbbbbbbbbbb"
            ),
            _finding(
                "a.py",
                (12, 14),
                "Later A issue",
                id="aaaaaaaa-2222-4222-8222-aaaaaaaaaaaa",
            ),
            _finding(
                "a.py",
                (3, 3),
                "Earlier A issue",
                id="cccccccc-3333-4333-8333-cccccccccccc",
            ),
        ],
        [],
    )

    assert output == (
        "3 finding(s) survived review filtering.\n"
        "0 finding(s) were filtered out before rendering. "
        f"See {tmp_path / 'dedup' / 'filtered_findings.json'} for details.\n\n"
        "a.py\n"
        "Line 3: Earlier A issue [id: cccccccc]\n"
        "Line 12-14: Later A issue [id: aaaaaaaa]\n\n"
        "b.py\n"
        "Line 20: B issue [id: bbbbbbbb]"
    )


def test_renders_structured_fields_as_labeled_text(tmp_path: Path) -> None:
    finding = _finding("a.py", (3, 3), "", id="dddddddd-4444-4444-8444-dddddddddddd")
    finding["problem_summary"] = "The retry is dropped."
    finding["action"] = "Move the return."

    output = _render(tmp_path, [finding], [])

    assert output.endswith(
        "a.py\n"
        "Line 3: **Problem:** The retry is dropped.\n\n"
        "**Suggested action:** Move the return. [id: dddddddd]"
    )


@pytest.mark.parametrize(
    ("confidence", "label"),
    [
        (0.2, "Line 3 (low confidence)"),
        (0.3, "Line 3"),
        (None, "Line 3"),
    ],
)
def test_marks_low_confidence_findings(
    tmp_path: Path, confidence: Any, label: str
) -> None:
    finding = _finding(
        "a.py", (3, 3), "Issue", id="eeeeeeee-5555-4555-8555-eeeeeeeeeeee"
    )
    finding["confidence"] = confidence

    output = _render(tmp_path, [finding], [])

    assert output.endswith(f"a.py\n{label}: Issue [id: eeeeeeee]")


def test_reports_filtered_count_and_artifact_path(tmp_path: Path) -> None:
    output = _render(
        tmp_path,
        [_finding("a.py", (1, 1), "survived")],
        [
            {
                **_finding("b.py", (2, 2), "filtered"),
                "grading_outcome": "filtered_dedup",
                "dedup_reason": "Duplicates an existing PR comment.",
            }
        ],
    )

    filtered_path = tmp_path / "dedup" / "filtered_findings.json"
    assert (
        "1 finding(s) were filtered out before rendering (1 dedup). "
        f"See {filtered_path} for details."
    ) in output


def test_filter_breakdown_includes_skill_and_conflict_labels(tmp_path: Path) -> None:
    """Cumulative filtering chain includes skill contravention and conflict labels."""
    output = _render(
        tmp_path,
        [_finding("a.py", (1, 1), "survived")],
        [
            {
                **_finding("b.py", (2, 2), "th"),
                "grading_outcome": "filtered_threshold",
            },
            {
                **_finding("c.py", (3, 3), "dd"),
                "grading_outcome": "filtered_dedup",
            },
            {
                **_finding("d.py", (4, 4), "gr"),
                "grading_outcome": "filtered_grader",
                "grader_reason": "no concrete change requested",
            },
            {
                **_finding("e.py", (5, 5), "cf1"),
                "grading_outcome": "filtered_skill_contravention",
                "contravened_skill_id": "loaded-skill",
                "skill_contravention_reason": "violates loaded skill policy",
            },
            {
                **_finding("f.py", (6, 6), "cf2"),
                "grading_outcome": "conflict_suppressed",
                "conflict_winner_skill_id": "winner",
                "conflict_reason": "opposite recommendation lost",
            },
            {
                **_finding("g.py", (7, 7), "cf3"),
                "grading_outcome": "conflict_suppressed",
                "conflict_winner_skill_id": "winner",
                "conflict_reason": "opposite recommendation lost",
            },
        ],
    )

    assert (
        "6 finding(s) were filtered out before rendering "
        "(1 threshold, 1 dedup, 1 grader, 1 skill, 2 conflict)."
    ) in output


def test_filter_breakdown_includes_all_three_sources(tmp_path: Path) -> None:
    """Q9: header line breaks down filter counts by source for human review."""
    output = _render(
        tmp_path,
        [_finding("a.py", (1, 1), "survived")],
        [
            {
                **_finding("b.py", (2, 2), "th"),
                "grading_outcome": "filtered_threshold",
            },
            {
                **_finding("b.py", (3, 3), "th2"),
                "grading_outcome": "filtered_threshold",
            },
            {
                **_finding("c.py", (4, 4), "dd"),
                "grading_outcome": "filtered_dedup",
            },
            {
                **_finding("d.py", (5, 5), "gr"),
                "grading_outcome": "filtered_grader",
                "grader_reason": "no concrete change requested",
            },
        ],
    )

    assert (
        "4 finding(s) were filtered out before rendering (2 threshold, 1 dedup, 1 grader)."
        in output
    )


def test_filter_breakdown_omits_zero_buckets(tmp_path: Path) -> None:
    """Only sources with count > 0 appear in the breakdown — keeps the line tight."""
    output = _render(
        tmp_path,
        [],
        [
            {
                **_finding("b.py", (2, 2), "gr"),
                "grading_outcome": "filtered_grader",
                "grader_reason": "no concrete change",
            },
        ],
    )

    assert "1 finding(s) were filtered out before rendering (1 grader)." in output
    # The breakdown segment lives between "rendering " and ". See"; check it
    # alone for non-grader buckets to avoid matching other parts of the output
    # (the artifact path contains "dedup" in its directory name).
    breakdown = output.split("rendering ")[1].split(". See")[0]
    assert "threshold" not in breakdown
    assert "dedup" not in breakdown


def test_no_breakdown_when_no_outcomes_present(tmp_path: Path) -> None:
    """Backwards compat: filtered findings without `grading_outcome` produce no breakdown."""
    output = _render(
        tmp_path,
        [_finding("a.py", (1, 1), "survived")],
        [_finding("b.py", (2, 2), "no-outcome")],
    )
    # No parenthetical breakdown segment — the line goes "rendering. See ..."
    # straight through, with no "(N <label>...)" between them.
    assert "1 finding(s) were filtered out before rendering. " in output
    assert "rendering (" not in output


def test_failed_open_note_is_surfaced(tmp_path: Path) -> None:
    """Q5: surface skipped_verdicts > 0 so reviewers know a finding wasn't actually graded."""
    output = _render(
        tmp_path,
        [
            {
                **_finding("a.py", (1, 1), "survivor"),
                "grading_outcome": "accepted_grader",
                "grader_reason": "no usable verdict — failed open to accept",
            },
            {
                **_finding("a.py", (2, 2), "real-survivor"),
                "grading_outcome": "accepted_grader",
                "grader_reason": "verified at lines 2",
            },
        ],
        [],
    )

    assert (
        "Note: 1 grader verdict was unparseable or missing; "
        "that finding appears unfiltered above."
    ) in output


def test_no_failed_open_note_when_all_verdicts_real(tmp_path: Path) -> None:
    output = _render(
        tmp_path,
        [
            {
                **_finding("a.py", (1, 1), "ok"),
                "grading_outcome": "accepted_grader",
                "grader_reason": "verified at lines 1",
            },
        ],
        [],
    )
    assert "Note:" not in output


def test_no_comments_still_reports_filtered_count(tmp_path: Path) -> None:
    output = _render(
        tmp_path,
        [],
        [_finding("b.py", (2, 2), "filtered")],
    )

    filtered_path = tmp_path / "dedup" / "filtered_findings.json"
    assert output == (
        "0 finding(s) survived review filtering.\n"
        f"1 finding(s) were filtered out before rendering. "
        f"See {filtered_path} for details.\n\n"
        "NO_COMMENTS"
    )


def test_renders_single_conflict_annotation_under_finding(tmp_path: Path) -> None:
    """Canonical Finding with one conflict_annotation: description preserved,
    annotation rendered as a labelled line beneath it."""
    output = _render(
        tmp_path,
        [
            {
                **_finding("a.py", (10, 10), "Use a singleton here"),
                "conflict_annotations": [
                    {
                        "skill_id": "dependency_injection",
                        "summary": "Inject this dependency rather than making it a singleton.",
                    }
                ],
            }
        ],
        [],
    )

    assert "Line 10: Use a singleton here" in output
    assert (
        "Conflicting view (dependency_injection): "
        "Inject this dependency rather than making it a singleton."
    ) in output


def test_renders_multiple_conflict_annotations_under_finding(tmp_path: Path) -> None:
    """3-way / N-way Cluster winner: every conflict_annotations entry renders
    under the same canonical Finding, in array order."""
    output = _render(
        tmp_path,
        [
            {
                **_finding("a.py", (5, 5), "Make this a singleton"),
                "conflict_annotations": [
                    {"skill_id": "skill_di", "summary": "Inject it instead."},
                    {"skill_id": "skill_factory", "summary": "Use a factory function."},
                ],
            }
        ],
        [],
    )

    di_line = "Conflicting view (skill_di): Inject it instead."
    factory_line = "Conflicting view (skill_factory): Use a factory function."
    assert di_line in output
    assert factory_line in output
    # Annotations preserve their input order, both fall under the same Finding,
    # and the original description is rendered unchanged above them.
    desc_pos = output.index("Line 5: Make this a singleton")
    di_pos = output.index(di_line)
    factory_pos = output.index(factory_line)
    assert desc_pos < di_pos < factory_pos


def test_finding_without_conflict_annotations_renders_unchanged(tmp_path: Path) -> None:
    """Regression: Findings missing conflict_annotations render exactly as
    before — no labelled block, no spurious newline."""
    output = _render(
        tmp_path,
        [
            _finding(
                "a.py",
                (1, 1),
                "plain finding",
                id="11111111-2222-4333-8444-555555555555",
            )
        ],
        [],
    )

    assert "Conflicting view" not in output
    assert output.endswith("Line 1: plain finding [id: 11111111]")


def test_includes_debug_reason_when_present(tmp_path: Path) -> None:
    output = _render(
        tmp_path,
        [
            _finding(
                "a.py",
                (1, 1),
                "description",
                debug_reason="The changed call path can pass None here.",
            )
        ],
        [],
    )

    assert "Line 1: description" in output
    assert "Debug reason: The changed call path can pass None here." in output


def test_main_writes_report_and_emits_json_summary(tmp_path: Path) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    report_path = tmp_path / "out" / "local_review.txt"
    _write_payload(surviving_path, [_finding("a.py", (1, 1), "issue")])
    _write_payload(filtered_path, [])

    buf = io.StringIO()
    with redirect_stdout(buf):
        code = render_local_comments.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--report-out",
                str(report_path),
            ]
        )

    assert code == 0
    summary = json.loads(buf.getvalue())
    assert summary == {
        "report_path": str(report_path),
        "surviving_count": 1,
        "filtered_count": 0,
    }
    # The Finding fixture has no `id`, so the render uses the missing-id
    # placeholder. The line still ends with the description plus the tag.
    assert (
        report_path.read_text(encoding="utf-8")
        .strip()
        .endswith("Line 1: issue [id: ?]")
    )


# --------- canonical Finding `id` prefix in rendered output (PRD: Code Review Canonical Finding ID) ---------


def test_rendered_line_carries_8char_id_prefix(tmp_path: Path) -> None:
    """Acceptance criterion: each rendered Finding line carries the 8-char
    `id` prefix in a recognisable position. The 8 chars are the leading hex
    of the UUID with hyphens stripped."""
    output = _render(
        tmp_path,
        [
            _finding(
                "src/a.py",
                (10, 10),
                "issue",
                id="deadbeef-cafe-4f00-9bad-feedfacedead",
            )
        ],
        [],
    )

    # Hyphens stripped, then take first 8 hex chars.
    assert "[id: deadbeef]" in output
    # The tag sits on the same line as the description.
    assert "Line 10: issue [id: deadbeef]" in output


def test_rendered_line_id_prefix_is_8_hex_chars_not_8_string_chars(
    tmp_path: Path,
) -> None:
    """The prefix is computed from hex (hyphens stripped), so a UUID whose
    first dash sits within the first 8 string-chars still yields 8 hex
    chars."""
    output = _render(
        tmp_path,
        [
            _finding(
                "src/a.py",
                (1, 1),
                "issue",
                id="1234567-1234-4234-8234-123456789abc",
            )
        ],
        [],
    )

    # First 8 hex chars of "1234567" + "1234" = "12345671"
    assert "[id: 12345671]" in output


def test_finding_without_id_renders_gracefully_with_placeholder(tmp_path: Path) -> None:
    """Acceptance criterion (defense-in-depth): a Finding missing `id`
    renders gracefully without crashing. Per-stage schemas make this
    unreachable in practice, but render is the last surface a developer
    sees, so it must not be where a malformed-LLM-output bug becomes a
    crash."""
    output = _render(
        tmp_path,
        [_finding("src/a.py", (5, 5), "issue without an id")],  # no id passed
        [],
    )

    # Render did not raise; the line is present, with the missing-id placeholder.
    assert "Line 5: issue without an id [id: ?]" in output


def test_finding_with_non_string_id_renders_gracefully(tmp_path: Path) -> None:
    """Defense-in-depth: an `id` that arrived as a non-string (e.g. an LLM
    emitted a number) renders the placeholder rather than crashing."""
    finding = _finding("src/a.py", (1, 1), "weird id type")
    finding["id"] = 12345  # not a string
    output = _render(tmp_path, [finding], [])

    assert "Line 1: weird id type [id: ?]" in output


def test_finding_with_empty_string_id_renders_gracefully(tmp_path: Path) -> None:
    """Defense-in-depth: an empty `id` string renders the placeholder rather
    than producing an empty `[id: ]` tag."""
    finding = _finding("src/a.py", (1, 1), "empty id")
    finding["id"] = ""
    output = _render(tmp_path, [finding], [])

    assert "Line 1: empty id [id: ?]" in output


def test_missing_findings_file_exits_1(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    missing = tmp_path / "missing.json"
    filtered_path = tmp_path / "filtered.json"
    report_path = tmp_path / "local_review.txt"
    _write_payload(filtered_path, [])

    with caplog.at_level("ERROR"):
        code = render_local_comments.main(
            [
                "--surviving-findings",
                str(missing),
                "--filtered-findings",
                str(filtered_path),
                "--report-out",
                str(report_path),
            ]
        )

    assert code == 1
    assert any("failed to read findings" in r.message.lower() for r in caplog.records)
    assert not report_path.exists()


# --------- top-level summary comments ---------


def _write_summaries(path: Path, summaries: list[dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"summaries": summaries}, indent=2) + "\n", encoding="utf-8"
    )


def _render_with_summaries(
    tmp_path: Path,
    surviving_findings: list[dict[str, Any]],
    filtered_findings: list[dict[str, Any]],
    summaries: list[dict[str, str]],
) -> str:
    surviving_path = tmp_path / "conflict" / "surviving_findings.json"
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    summaries_path = tmp_path / "summaries" / "summaries.json"
    _write_payload(surviving_path, surviving_findings)
    _write_payload(filtered_path, filtered_findings)
    _write_summaries(summaries_path, summaries)
    return render_local_comments.render_local_comments(
        surviving_findings_path=surviving_path,
        filtered_findings_path=filtered_path,
        summaries_path=summaries_path,
    )


def test_summaries_section_appended_with_findings(tmp_path: Path) -> None:
    output = _render_with_summaries(
        tmp_path,
        [_finding("a.py", (1, 1), "issue")],
        [],
        [
            {
                "skill_id": "review-logic-correctness",
                "summary": "Looks coherent overall.",
            }
        ],
    )

    assert "1 top-level summary comment(s) (not subject to quality gates):" in output
    assert "[review-logic-correctness] Looks coherent overall." in output


def test_summaries_section_appended_when_no_findings(tmp_path: Path) -> None:
    output = _render_with_summaries(
        tmp_path,
        [],
        [],
        [{"skill_id": "skill-a", "summary": "Overview text."}],
    )

    # NO_COMMENTS is still emitted for findings, but the summary follows it.
    assert "NO_COMMENTS" in output
    assert "[skill-a] Overview text." in output


def test_no_summaries_section_when_none(tmp_path: Path) -> None:
    output = _render_with_summaries(
        tmp_path,
        [_finding("a.py", (1, 1), "issue")],
        [],
        [],
    )

    assert "top-level summary comment" not in output


def test_render_without_summaries_path_is_backward_compatible(tmp_path: Path) -> None:
    output = _render(tmp_path, [_finding("a.py", (1, 1), "issue")], [])

    assert "top-level summary comment" not in output


def test_main_renders_summaries_section(tmp_path: Path) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    summaries_path = tmp_path / "summaries.json"
    report_path = tmp_path / "out" / "local_review.txt"
    _write_payload(surviving_path, [_finding("a.py", (1, 1), "issue")])
    _write_payload(filtered_path, [])
    _write_summaries(summaries_path, [{"skill_id": "s", "summary": "A summary."}])

    buf = io.StringIO()
    with redirect_stdout(buf):
        code = render_local_comments.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--summaries",
                str(summaries_path),
                "--report-out",
                str(report_path),
            ]
        )

    assert code == 0
    assert "[s] A summary." in report_path.read_text(encoding="utf-8")


def test_main_tolerates_missing_summaries_file(tmp_path: Path) -> None:
    surviving_path = tmp_path / "surviving.json"
    filtered_path = tmp_path / "filtered.json"
    report_path = tmp_path / "out" / "local_review.txt"
    _write_payload(surviving_path, [_finding("a.py", (1, 1), "issue")])
    _write_payload(filtered_path, [])

    buf = io.StringIO()
    with redirect_stdout(buf):
        code = render_local_comments.main(
            [
                "--surviving-findings",
                str(surviving_path),
                "--filtered-findings",
                str(filtered_path),
                "--summaries",
                str(tmp_path / "does_not_exist.json"),
                "--report-out",
                str(report_path),
            ]
        )

    assert code == 0
    assert report_path.exists()
