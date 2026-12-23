"""Tests for merge_findings.py."""

from __future__ import annotations

import io
import json
import uuid
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import merge_findings


def _write_skill_findings(
    findings_dir: Path,
    skill_id: str,
    findings: list[dict[str, Any]],
    triggered_by: list[str] | None = None,
) -> Path:
    findings_dir.mkdir(parents=True, exist_ok=True)
    payload = {
        "skill_id": skill_id,
        "triggered_by": triggered_by if triggered_by is not None else ["always_review"],
        "findings": findings,
    }
    path = findings_dir / f"{skill_id.replace('/', '_')}.json"
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
    return path


def _finding(
    file_path: str = "src/a.py",
    line_range: tuple[int, int] = (1, 2),
    description: str = "desc",
    confidence: float = 0.8,
    severity: float = 0.7,
) -> dict[str, Any]:
    return {
        "file_path": file_path,
        "line_range": list(line_range),
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }


_DEFAULT_DIFF = """\
diff --git a/src/a.py b/src/a.py
--- a/src/a.py
+++ b/src/a.py
@@ -1,1 +1,3 @@
+line one
+line two
"""


def _write_diff(tmp_path: Path, diff_text: str = _DEFAULT_DIFF) -> Path:
    diff_path = tmp_path / "pr.diff"
    diff_path.write_text(diff_text, encoding="utf-8")
    return diff_path


def _run(
    findings_dir: Path,
    tmp_path: Path,
    *,
    diff_text: str = _DEFAULT_DIFF,
) -> tuple[int, Path, Path, dict[str, Any]]:
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path, diff_text)
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )
    summary = json.loads(buf.getvalue().strip()) if rc == 0 else {}
    return rc, surviving_out, filtered_out, summary


def test_empty_findings_dir_writes_empty_outputs(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    findings_dir.mkdir()

    rc, surviving_out, filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary == {
        "surviving_count": 0,
        "filtered_count": 0,
        "skipped_skill_files": 0,
    }
    assert json.loads(surviving_out.read_text()) == {"findings": []}
    assert json.loads(filtered_out.read_text()) == {"findings": []}


def test_missing_findings_dir_treated_as_no_findings(tmp_path: Path) -> None:
    findings_dir = tmp_path / "does-not-exist"

    rc, surviving_out, filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 0
    assert json.loads(surviving_out.read_text()) == {"findings": []}


def test_merge_clamps_oversized_line_range(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [_finding(line_range=(80, 221), description="wide cite")],
    )

    diff = (
        "diff --git a/src/a.py b/src/a.py\n"
        "--- a/src/a.py\n"
        "+++ b/src/a.py\n"
        "@@ -220,1 +220,2 @@\n"
        " context line\n"
        "+changed at 221\n"
    )

    rc, surviving_out, _, _summary = _run(findings_dir, tmp_path, diff_text=diff)

    assert rc == 0
    findings = json.loads(surviving_out.read_text())["findings"]
    assert findings[0]["line_range"] == [221, 221]


def test_merge_preserves_invalid_line_range_without_crashing(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(line_range=(0, 5), description="invalid range"),
            _finding(description="valid", line_range=(1, 1)),
        ],
    )

    rc, surviving_out, filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 1
    assert summary["filtered_count"] == 1
    findings = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert findings[0]["description"] == "valid"
    assert filtered[0]["description"] == "invalid range"
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_single_skill_findings_are_merged_with_canonical_id(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(description="one", line_range=(1, 1)),
            _finding(
                description="two", line_range=(2, 2), confidence=0.3, severity=0.2
            ),
        ],
    )

    rc, surviving_out, _, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary == {
        "surviving_count": 2,
        "filtered_count": 0,
        "skipped_skill_files": 0,
    }
    findings = json.loads(surviving_out.read_text())["findings"]
    assert len(findings) == 2
    assert {f["description"] for f in findings} == {"one", "two"}
    for f in findings:
        assert f["skill_id"] == "review-x"
        assert f["triggered_by"] == ["always_review"]
        # canonical id present and valid uuid4
        uuid.UUID(f["id"], version=4)


def test_structured_finding_gets_composed_description(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    finding = _finding(line_range=(1, 1))
    del finding["description"]
    finding["problem_summary"] = "The retry is dropped."
    finding["action"] = "Move the return."
    _write_skill_findings(findings_dir, "review-x", [finding])

    rc, surviving_out, _, _ = _run(findings_dir, tmp_path)

    assert rc == 0
    [merged] = json.loads(surviving_out.read_text())["findings"]
    assert merged["description"] == (
        "**Problem:** The retry is dropped.\n\n**Suggested action:** Move the return."
    )
    assert merged["problem_summary"] == "The retry is dropped."
    assert merged["action"] == "Move the return."


def test_low_confidence_finding_is_kept(tmp_path: Path) -> None:
    """The whole point of removing the threshold filter: low-conf findings survive."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(
                description="low", line_range=(1, 1), confidence=0.1, severity=0.1
            ),
        ],
    )

    rc, surviving_out, _, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 1
    findings = json.loads(surviving_out.read_text())["findings"]
    assert findings[0]["description"] == "low"
    assert findings[0]["confidence"] == 0.1
    assert findings[0]["severity"] == 0.1


def test_multiple_skills_findings_merged_in_lexical_skill_order(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir, "review-b", [_finding(description="from-b", line_range=(1, 1))]
    )
    _write_skill_findings(
        findings_dir, "review-a", [_finding(description="from-a", line_range=(2, 2))]
    )

    rc, surviving_out, _, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 2
    findings = json.loads(surviving_out.read_text())["findings"]
    # lexical order by filename: review-a.json before review-b.json
    assert [f["skill_id"] for f in findings] == ["review-a", "review-b"]
    assert [f["description"] for f in findings] == ["from-a", "from-b"]


def test_malformed_skill_file_is_skipped_not_fatal(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    findings_dir.mkdir()
    (findings_dir / "broken.json").write_text("{ not valid json", encoding="utf-8")
    _write_skill_findings(
        findings_dir, "review-good", [_finding(description="ok", line_range=(1, 1))]
    )

    rc, surviving_out, _, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary == {
        "surviving_count": 1,
        "filtered_count": 0,
        "skipped_skill_files": 1,
    }
    findings = json.loads(surviving_out.read_text())["findings"]
    assert findings[0]["description"] == "ok"


def test_stray_id_on_input_is_overwritten(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    finding = _finding()
    finding["id"] = "stray-non-uuid-from-llm"
    _write_skill_findings(findings_dir, "review-x", [finding])

    rc, surviving_out, _, _ = _run(findings_dir, tmp_path)

    assert rc == 0
    findings = json.loads(surviving_out.read_text())["findings"]
    assert findings[0]["id"] != "stray-non-uuid-from-llm"
    uuid.UUID(findings[0]["id"], version=4)


def test_findings_dir_is_a_file_is_an_error(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    findings_dir.write_text("oops")  # is a file, not a directory

    rc, *_ = _run(findings_dir, tmp_path)

    assert rc == 1


def test_creates_missing_output_dirs(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(findings_dir, "review-x", [_finding(line_range=(1, 1))])

    surviving_out = tmp_path / "deep" / "nested" / "dir" / "surviving_findings.json"
    filtered_out = tmp_path / "deep" / "nested" / "dir" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path)

    rc = merge_findings.main(
        [
            "--findings-dir",
            str(findings_dir),
            "--diff-path",
            str(diff_path),
            "--surviving-out",
            str(surviving_out),
            "--filtered-out",
            str(filtered_out),
        ]
    )

    assert rc == 0
    assert surviving_out.exists()
    assert filtered_out.exists()


def test_default_id_factory_produces_uuid4() -> None:
    raw = merge_findings._default_id_factory()
    assert uuid.UUID(raw, version=4)


def test_id_factory_seam_is_used(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(description="a", line_range=(1, 1)),
            _finding(description="b", line_range=(2, 2)),
        ],
    )

    counter = iter(["id-0", "id-1", "id-2", "id-3"])
    diff_path = _write_diff(tmp_path)
    changed = merge_findings.parse_changed_new_lines(
        diff_path.read_text(encoding="utf-8")
    )
    surviving, filtered, _ = merge_findings.merge_findings(
        findings_dir,
        id_factory=lambda: next(counter),
        changed_by_file=changed,
    )

    assert [f["id"] for f in surviving] == ["id-0", "id-1"]
    assert filtered == []


def _run_with_generated(
    findings_dir: Path,
    tmp_path: Path,
    generated_paths: list[str],
    *,
    diff_text: str = _DEFAULT_DIFF,
) -> tuple[int, Path, Path, dict[str, Any]]:
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path, diff_text)
    generated_path = tmp_path / "generated_files.txt"
    body = "\n".join(generated_paths)
    generated_path.write_text(body + "\n" if body else "", encoding="utf-8")
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--generated-files",
                str(generated_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )
    summary = json.loads(buf.getvalue().strip()) if rc == 0 else {}
    return rc, surviving_out, filtered_out, summary


def test_generated_file_finding_is_filtered(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(file_path="src/a.py", description="real", line_range=(1, 1)),
            _finding(
                file_path="src/gen.pb.py", description="generated", line_range=(1, 1)
            ),
        ],
    )

    diff = (
        "diff --git a/src/a.py b/src/a.py\n"
        "--- a/src/a.py\n"
        "+++ b/src/a.py\n"
        "@@ -1,1 +1,2 @@\n"
        "+changed a\n"
        "diff --git a/src/gen.pb.py b/src/gen.pb.py\n"
        "--- a/src/gen.pb.py\n"
        "+++ b/src/gen.pb.py\n"
        "@@ -1,1 +1,2 @@\n"
        "+changed gen\n"
    )

    rc, surviving_out, filtered_out, summary = _run_with_generated(
        findings_dir, tmp_path, ["src/gen.pb.py"], diff_text=diff
    )

    assert rc == 0
    assert summary == {
        "surviving_count": 1,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    surviving = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert surviving[0]["description"] == "real"
    assert filtered[0]["description"] == "generated"
    # Generated drops reuse the existing reason (no new telemetry reason yet).
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_generated_file_filter_drops_even_when_anchored(tmp_path: Path) -> None:
    """A generated-file finding is dropped even when its line_range IS in-range —
    the generated-file check runs before the diff-range check."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [_finding(file_path="src/gen.pb.py", description="gen", line_range=(1, 1))],
    )

    # Diff genuinely changes line 1 of the generated file, so a non-generated
    # finding here would survive the out_of_diff_range check.
    diff = (
        "diff --git a/src/gen.pb.py b/src/gen.pb.py\n"
        "--- a/src/gen.pb.py\n"
        "+++ b/src/gen.pb.py\n"
        "@@ -1,1 +1,2 @@\n"
        "+changed gen line\n"
    )

    rc, surviving_out, filtered_out, summary = _run_with_generated(
        findings_dir, tmp_path, ["src/gen.pb.py"], diff_text=diff
    )

    assert rc == 0
    assert summary == {
        "surviving_count": 0,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    assert json.loads(surviving_out.read_text())["findings"] == []
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_generated_file_drop_normalizes_diff_prefixed_path(tmp_path: Path) -> None:
    """A finding whose file_path carries a diff `b/` prefix is still matched against
    the (repo-relative) generated set and dropped."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [_finding(file_path="b/src/gen.pb.py", description="gen", line_range=(1, 1))],
    )

    diff = (
        "diff --git a/src/gen.pb.py b/src/gen.pb.py\n"
        "--- a/src/gen.pb.py\n"
        "+++ b/src/gen.pb.py\n"
        "@@ -1,1 +1,2 @@\n"
        "+changed gen line\n"
    )

    rc, surviving_out, filtered_out, summary = _run_with_generated(
        findings_dir, tmp_path, ["src/gen.pb.py"], diff_text=diff
    )

    assert rc == 0
    assert summary["surviving_count"] == 0
    assert summary["filtered_count"] == 1
    assert json.loads(surviving_out.read_text())["findings"] == []
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_no_generated_files_arg_keeps_findings(tmp_path: Path) -> None:
    """Backward compatible: omitting --generated-files filters nothing as generated."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir, "review-x", [_finding(line_range=(1, 1), description="kept")]
    )

    rc, surviving_out, _filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 1
    surviving = json.loads(surviving_out.read_text())["findings"]
    assert surviving[0]["description"] == "kept"


def test_missing_generated_files_path_is_tolerated(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir, "review-x", [_finding(line_range=(1, 1), description="kept")]
    )
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path)

    rc = merge_findings.main(
        [
            "--findings-dir",
            str(findings_dir),
            "--diff-path",
            str(diff_path),
            "--generated-files",
            str(tmp_path / "does_not_exist.txt"),
            "--surviving-out",
            str(surviving_out),
            "--filtered-out",
            str(filtered_out),
        ]
    )

    assert rc == 0
    surviving = json.loads(surviving_out.read_text())["findings"]
    assert surviving[0]["description"] == "kept"


def _run_with_review_sets(
    findings_dir: Path,
    tmp_path: Path,
    review_sets: dict[str, Any],
    *,
    diff_text: str = _DEFAULT_DIFF,
) -> tuple[int, Path, Path, dict[str, Any]]:
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path, diff_text)
    review_sets_path = tmp_path / "review_sets.json"
    review_sets_path.write_text(json.dumps(review_sets), encoding="utf-8")
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--review-sets",
                str(review_sets_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )
    summary = json.loads(buf.getvalue().strip()) if rc == 0 else {}
    return rc, surviving_out, filtered_out, summary


_TWO_FILE_DIFF = (
    "diff --git a/src/a.py b/src/a.py\n"
    "--- a/src/a.py\n"
    "+++ b/src/a.py\n"
    "@@ -1,1 +1,2 @@\n"
    "+changed a\n"
    "diff --git a/src/b.py b/src/b.py\n"
    "--- a/src/b.py\n"
    "+++ b/src/b.py\n"
    "@@ -1,1 +1,2 @@\n"
    "+changed b\n"
)


def test_out_of_review_set_finding_is_filtered(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-localization",
        [
            _finding(file_path="src/a.py", description="in scope", line_range=(1, 1)),
            _finding(
                file_path="src/b.py", description="out of scope", line_range=(1, 1)
            ),
        ],
    )

    rc, surviving_out, filtered_out, summary = _run_with_review_sets(
        findings_dir,
        tmp_path,
        {"skills": {"review-localization": {"files": ["src/a.py"]}}},
        diff_text=_TWO_FILE_DIFF,
    )

    assert rc == 0
    assert summary == {
        "surviving_count": 1,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    surviving = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert surviving[0]["description"] == "in scope"
    assert filtered[0]["description"] == "out of scope"
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_REVIEW_SET


def test_review_set_enforced_via_filename_not_payload_skill_id(tmp_path: Path) -> None:
    """The backstop keys off the findings filename, so a scoped reviewer cannot
    dodge its review set by writing a wrong/missing skill_id in the payload."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-localization",
        [
            _finding(file_path="src/a.py", description="in scope", line_range=(1, 1)),
            _finding(
                file_path="src/b.py", description="out of scope", line_range=(1, 1)
            ),
        ],
    )
    # The file is named for the scoped skill, but the payload misattributes its id.
    payload_path = findings_dir / "review-localization.json"
    payload = json.loads(payload_path.read_text())
    payload["skill_id"] = "some-other-skill"
    payload_path.write_text(json.dumps(payload), encoding="utf-8")

    rc, surviving_out, filtered_out, summary = _run_with_review_sets(
        findings_dir,
        tmp_path,
        {"skills": {"review-localization": {"files": ["src/a.py"]}}},
        diff_text=_TWO_FILE_DIFF,
    )

    assert rc == 0
    assert summary["surviving_count"] == 1
    assert summary["filtered_count"] == 1
    surviving = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert surviving[0]["description"] == "in scope"
    assert filtered[0]["description"] == "out of scope"
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_REVIEW_SET


def test_unscoped_skill_is_not_review_set_filtered(tmp_path: Path) -> None:
    """A skill absent from the review-sets manifest is unrestricted."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-logic",
        [_finding(file_path="src/b.py", description="kept", line_range=(1, 1))],
    )

    rc, surviving_out, _filtered, summary = _run_with_review_sets(
        findings_dir,
        tmp_path,
        {"skills": {"review-localization": {"files": ["src/a.py"]}}},
        diff_text=_TWO_FILE_DIFF,
    )

    assert rc == 0
    assert summary["surviving_count"] == 1
    surviving = json.loads(surviving_out.read_text())["findings"]
    assert surviving[0]["description"] == "kept"


def test_review_set_normalizes_diff_prefixed_path(tmp_path: Path) -> None:
    """A finding whose file_path carries a diff `b/` prefix still matches the set."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-localization",
        [_finding(file_path="b/src/a.py", description="in scope", line_range=(1, 1))],
    )

    rc, surviving_out, _filtered, summary = _run_with_review_sets(
        findings_dir,
        tmp_path,
        {"skills": {"review-localization": {"files": ["src/a.py"]}}},
        diff_text=_TWO_FILE_DIFF,
    )

    assert rc == 0
    assert summary["surviving_count"] == 1
    surviving = json.loads(surviving_out.read_text())["findings"]
    assert surviving[0]["description"] == "in scope"


def test_no_review_sets_arg_keeps_findings(tmp_path: Path) -> None:
    """Backward compatible: omitting --review-sets enforces no scoping."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir, "review-x", [_finding(line_range=(1, 1), description="kept")]
    )

    rc, surviving_out, _filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 1


def test_out_of_diff_range_finding_is_filtered(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(description="anchored", line_range=(1, 1)),
            _finding(description="unchanged", line_range=(99, 99)),
        ],
    )

    rc, surviving_out, filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary == {
        "surviving_count": 1,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    surviving = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert surviving[0]["description"] == "anchored"
    assert filtered[0]["description"] == "unchanged"
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_changed_lines_artifact_narrows_validation_inside_retained_hunk(
    tmp_path: Path,
) -> None:
    """Hunk-expanded pr.diff must not widen deterministic anchoring.

    Regression for Faire Review incremental scoping: a large original PR hunk
    is retained because a later 5-line edit intersects it, but findings on
    historical `+` lines in that hunk must be `out_of_diff_range` while findings
    on the true incremental lines survive.
    """
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "codex_review",
        [
            _finding(
                file_path="BrandPageGridLayoutFetcher.kt",
                description="historical plus line",
                line_range=(141, 145),
            ),
            _finding(
                file_path="BrandPageGridLayoutFetcher.kt",
                description="true incremental",
                line_range=(207, 211),
            ),
        ],
    )

    hunk_expanded_diff = (
        "diff --git a/BrandPageGridLayoutFetcher.kt "
        "b/BrandPageGridLayoutFetcher.kt\n"
        "--- a/BrandPageGridLayoutFetcher.kt\n"
        "+++ b/BrandPageGridLayoutFetcher.kt\n"
        "@@ -140,0 +141,75 @@\n" + "".join(f"+line{n}\n" for n in range(141, 216))
    )
    changed_lines = {
        "files": {
            "BrandPageGridLayoutFetcher.kt": [207, 208, 209, 210, 211],
        }
    }

    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path, hunk_expanded_diff)
    changed_lines_path = tmp_path / "changed_lines.json"
    changed_lines_path.write_text(json.dumps(changed_lines) + "\n", encoding="utf-8")

    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--changed-lines-path",
                str(changed_lines_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )
    summary = json.loads(buf.getvalue().strip())

    assert rc == 0
    assert summary == {
        "surviving_count": 1,
        "filtered_count": 1,
        "skipped_skill_files": 0,
    }
    surviving = json.loads(surviving_out.read_text())["findings"]
    filtered = json.loads(filtered_out.read_text())["findings"]
    assert surviving[0]["description"] == "true incremental"
    assert filtered[0]["description"] == "historical plus line"
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_missing_changed_lines_option_falls_back_to_diff(tmp_path: Path) -> None:
    """Legacy compatibility: omitting --changed-lines-path still parses --diff-path."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [
            _finding(description="in diff", line_range=(1, 1)),
            _finding(description="outside", line_range=(50, 50)),
        ],
    )

    rc, surviving_out, filtered_out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert summary["surviving_count"] == 1
    assert summary["filtered_count"] == 1
    assert (
        json.loads(surviving_out.read_text())["findings"][0]["description"] == "in diff"
    )
    assert (
        json.loads(filtered_out.read_text())["findings"][0]["filter_reason"]
        == merge_findings.OUT_OF_DIFF_RANGE
    )


def test_explicit_missing_changed_lines_path_fails_closed(tmp_path: Path) -> None:
    """When --changed-lines-path is set but absent, do not fall open to pr.diff."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [_finding(description="would survive via diff", line_range=(1, 1))],
    )
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path)

    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--changed-lines-path",
                str(tmp_path / "missing_changed_lines.json"),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )

    assert rc == 1
    assert not surviving_out.exists()
    assert not filtered_out.exists()
    assert buf.getvalue().strip() == ""


def test_explicit_malformed_changed_lines_path_fails_closed(tmp_path: Path) -> None:
    """When --changed-lines-path is set but malformed, refuse pr.diff fallback."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "review-x",
        [_finding(description="would survive via diff", line_range=(1, 1))],
    )
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path)
    bad_path = tmp_path / "changed_lines.json"
    bad_path.write_text('{"files": "nope"}\n', encoding="utf-8")

    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--changed-lines-path",
                str(bad_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )

    assert rc == 1
    assert not surviving_out.exists()
    assert not filtered_out.exists()
    assert buf.getvalue().strip() == ""


_PURE_DELETION_DIFF = """\
diff --git a/src/a.py b/src/a.py
--- a/src/a.py
+++ b/src/a.py
@@ -100,4 +100,2 @@ def foo():
     keep = True
-    guard()
-    abort()
     keep_two = True
"""


def _run_with_changed_lines(
    findings_dir: Path, tmp_path: Path, changed_lines: dict[str, Any]
) -> tuple[dict[str, Any], list[dict[str, Any]], list[dict[str, Any]]]:
    surviving_out = tmp_path / "graded" / "surviving_findings.json"
    filtered_out = tmp_path / "graded" / "filtered_findings.json"
    diff_path = _write_diff(tmp_path, _PURE_DELETION_DIFF)
    changed_lines_path = tmp_path / "changed_lines.json"
    changed_lines_path.write_text(json.dumps(changed_lines) + "\n", encoding="utf-8")
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = merge_findings.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--diff-path",
                str(diff_path),
                "--changed-lines-path",
                str(changed_lines_path),
                "--surviving-out",
                str(surviving_out),
                "--filtered-out",
                str(filtered_out),
            ]
        )
    assert rc == 0
    return (
        json.loads(buf.getvalue().strip()),
        json.loads(surviving_out.read_text())["findings"],
        json.loads(filtered_out.read_text())["findings"],
    )


def test_left_side_finding_on_deleted_line_survives_pure_deletion(
    tmp_path: Path,
) -> None:
    """A PR that only deletes code can still produce a blocking finding."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [
            {
                **_finding(description="guard removed", line_range=(101, 101)),
                "side": "left",
            },
        ],
    )

    summary, surviving, filtered = _run_with_changed_lines(
        findings_dir,
        tmp_path,
        {"files": {}, "deleted": {"src/a.py": [101, 102]}},
    )

    assert summary["surviving_count"] == 1
    assert filtered == []
    assert surviving[0]["description"] == "guard removed"
    # Canonical spelling for downstream stages.
    assert surviving[0]["side"] == "LEFT"


def test_left_side_finding_off_deleted_lines_is_filtered(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [
            {
                **_finding(description="unchanged code", line_range=(90, 90)),
                "side": "LEFT",
            }
        ],
    )

    _, surviving, filtered = _run_with_changed_lines(
        findings_dir,
        tmp_path,
        {"files": {}, "deleted": {"src/a.py": [101, 102]}},
    )

    assert surviving == []
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE


def test_right_side_finding_cannot_cite_deleted_line_numbers(tmp_path: Path) -> None:
    """Without `side: LEFT`, deleted-line numbers are not eligible anchors."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [_finding(description="no side", line_range=(101, 101))],
    )

    _, surviving, filtered = _run_with_changed_lines(
        findings_dir,
        tmp_path,
        {"files": {}, "deleted": {"src/a.py": [101, 102]}},
    )

    assert surviving == []
    assert filtered[0]["filter_reason"] == merge_findings.OUT_OF_DIFF_RANGE
    assert "side" not in filtered[0]


def test_left_side_finding_is_filtered_by_old_artifact(tmp_path: Path) -> None:
    """An artifact written before `deleted` existed has no eligible LEFT line."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [{**_finding(line_range=(101, 101)), "side": "LEFT"}],
    )

    _, surviving, _ = _run_with_changed_lines(findings_dir, tmp_path, {"files": {}})

    assert surviving == []


def test_left_side_anchor_falls_back_to_diff_deletions(tmp_path: Path) -> None:
    """Legacy callers without --changed-lines-path parse deletions from the diff."""
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [{**_finding(line_range=(102, 102)), "side": "LEFT"}],
    )

    rc, surviving_out, _, summary = _run(
        findings_dir, tmp_path, diff_text=_PURE_DELETION_DIFF
    )

    assert rc == 0
    assert summary["surviving_count"] == 1


def test_non_left_side_value_is_dropped(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_findings(
        findings_dir,
        "cursor_review",
        [{**_finding(line_range=(1, 1)), "side": "RIGHT"}],
    )

    rc, surviving_out, _, _ = _run(findings_dir, tmp_path)

    assert rc == 0
    surviving = json.loads(surviving_out.read_text())["findings"]
    assert "side" not in surviving[0]
