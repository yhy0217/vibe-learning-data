"""Tests for prepare_grading_inputs.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import prepare_grading_inputs
import pytest


def _finding(
    *,
    file_path: str = "src/a.py",
    line_range: tuple[int, int] = (10, 12),
    description: str = "desc",
    confidence: float = 0.8,
    severity: float = 0.7,
    skill_id: str = "skill/a",
    triggered_by: list[str] | None = None,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Construct a dedup-surviving finding (mirrors the apply_dedup_filter shape)."""
    finding: dict[str, Any] = {
        "skill_id": skill_id,
        "triggered_by": triggered_by if triggered_by is not None else ["always_review"],
        "file_path": file_path,
        "line_range": list(line_range),
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }
    if extra:
        finding.update(extra)
    return finding


def _write_payload(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n",
        encoding="utf-8",
    )


def _run(payload_path: Path) -> tuple[int, dict[str, Any]]:
    """Invoke main() and return (exit_code, stdout_json)."""
    argv = ["--surviving-findings", str(payload_path)]
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = prepare_grading_inputs.main(argv)
    stdout = buf.getvalue().strip()
    parsed = json.loads(stdout) if stdout else {}
    return code, parsed


def test_emits_one_entry_per_surviving_finding(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [
            _finding(file_path="a.py", line_range=(1, 1), description="d1"),
            _finding(file_path="b.py", line_range=(5, 8), description="d2"),
        ],
    )

    code, summary = _run(payload_path)

    assert code == 0
    entries = summary["findings_to_grade"]
    assert len(entries) == 2
    assert [e["idx"] for e in entries] == [0, 1]
    assert entries[0]["file_path"] == "a.py"
    assert entries[1]["line_start"] == 5
    assert entries[1]["line_end"] == 8
    assert entries[1]["line_range"] == [5, 8]


def test_skill_id_is_dropped_from_grading_entry(tmp_path: Path) -> None:
    """Q4: the grader must not see skill_id, lest it reason 'this came from a real rule'."""
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [_finding(skill_id="some/skill", triggered_by=["file:foo"])],
    )

    code, summary = _run(payload_path)

    assert code == 0
    entry = summary["findings_to_grade"][0]
    assert "skill_id" not in entry
    assert "triggered_by" not in entry


def test_preserves_debug_reason_when_present(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [_finding(extra={"debug_reason": "evidence of bug"})],
    )

    code, summary = _run(payload_path)

    assert code == 0
    assert summary["findings_to_grade"][0]["debug_reason"] == "evidence of bug"


def test_omits_debug_reason_when_absent(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(payload_path, [_finding()])

    code, summary = _run(payload_path)

    assert code == 0
    assert "debug_reason" not in summary["findings_to_grade"][0]


def test_idx_is_0_based_and_stable(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [
            _finding(description="zero"),
            _finding(description="one"),
            _finding(description="two"),
        ],
    )

    code, summary = _run(payload_path)

    assert code == 0
    entries = summary["findings_to_grade"]
    assert [(e["idx"], e["description"]) for e in entries] == [
        (0, "zero"),
        (1, "one"),
        (2, "two"),
    ]


def test_skips_finding_with_invalid_line_range(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(
        json.dumps(
            {
                "findings": [
                    _finding(description="kept"),
                    {**_finding(description="bad-range"), "line_range": "nope"},
                    {**_finding(description="bad-list"), "line_range": [1]},
                    {
                        **_finding(description="bool-numbers"),
                        "line_range": [True, False],
                    },
                ]
            }
        ),
        encoding="utf-8",
    )

    code, summary = _run(payload_path)

    assert code == 0
    descriptions = [e["description"] for e in summary["findings_to_grade"]]
    assert descriptions == ["kept"]


def test_skips_finding_with_missing_file_path(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(
        json.dumps(
            {
                "findings": [
                    {**_finding(description="kept")},
                    {**_finding(description="empty-path"), "file_path": ""},
                    {**_finding(description="missing-path"), "file_path": None},
                ]
            }
        ),
        encoding="utf-8",
    )

    code, summary = _run(payload_path)

    assert code == 0
    descriptions = [e["description"] for e in summary["findings_to_grade"]]
    assert descriptions == ["kept"]


def test_skips_finding_with_missing_description(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(
        json.dumps(
            {
                "findings": [
                    {**_finding(description="kept")},
                    {**_finding(), "description": ""},
                    {**_finding(), "description": None},
                ]
            }
        ),
        encoding="utf-8",
    )

    code, summary = _run(payload_path)

    assert code == 0
    descriptions = [e["description"] for e in summary["findings_to_grade"]]
    assert descriptions == ["kept"]


def test_structured_finding_is_graded_on_composed_text(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [
            {
                **_finding(),
                "description": "",
                "problem_summary": "The retry is dropped.",
                "action": "Move the return.",
            }
        ],
    )

    code, summary = _run(payload_path)

    assert code == 0
    [entry] = summary["findings_to_grade"]
    assert entry["description"] == (
        "**Problem:** The retry is dropped.\n\n**Suggested action:** Move the return."
    )


def test_structured_finding_is_graded_on_fields_dedup_rewrote(tmp_path: Path) -> None:
    """Dedup edits the fields and leaves the `description` composed before it."""
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [
            {
                **_finding(),
                "description": "**Problem:** Pre-dedup wording.",
                "problem_summary": "Merged wording from the duplicates.",
                "action": "Move the return.",
            }
        ],
    )

    code, summary = _run(payload_path)

    assert code == 0
    [entry] = summary["findings_to_grade"]
    assert entry["description"] == (
        "**Problem:** Merged wording from the duplicates.\n\n"
        "**Suggested action:** Move the return."
    )


def test_idx_remains_input_index_even_when_some_findings_skipped(
    tmp_path: Path,
) -> None:
    """If finding at input index 1 is skipped, entry at idx=2 is still input-index 2."""
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(
        json.dumps(
            {
                "findings": [
                    _finding(description="zero"),
                    {**_finding(), "file_path": ""},  # skipped
                    _finding(description="two"),
                ]
            }
        ),
        encoding="utf-8",
    )

    code, summary = _run(payload_path)

    assert code == 0
    entries = summary["findings_to_grade"]
    assert [(e["idx"], e["description"]) for e in entries] == [
        (0, "zero"),
        (2, "two"),
    ]


def test_missing_input_file_returns_empty_array(tmp_path: Path) -> None:
    """Fail-open: a missing surviving_findings.json means zero findings to grade."""
    payload_path = tmp_path / "missing.json"

    code, summary = _run(payload_path)

    assert code == 0
    assert summary == {"findings_to_grade": []}


def test_empty_findings_array(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(payload_path, [])

    code, summary = _run(payload_path)

    assert code == 0
    assert summary == {"findings_to_grade": []}


def test_payload_with_no_findings_key(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(json.dumps({"other": "thing"}), encoding="utf-8")

    code, summary = _run(payload_path)

    assert code == 0
    assert summary == {"findings_to_grade": []}


def test_invalid_json_root_returns_error(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text("not json at all", encoding="utf-8")

    code, _ = _run(payload_path)
    assert code == 1


def test_non_object_root_returns_error(tmp_path: Path) -> None:
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_text(json.dumps([1, 2, 3]), encoding="utf-8")

    code, _ = _run(payload_path)
    assert code == 1


def test_cli_requires_surviving_findings_arg() -> None:
    with pytest.raises(SystemExit) as exc:
        prepare_grading_inputs.main([])
    assert exc.value.code == 2


def _write_snapshot(root: Path, rel: str) -> Path:
    path = root / f"{rel}.head"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("head\n", encoding="utf-8")
    return path


def test_skill_finding_points_at_head_snapshot(tmp_path: Path) -> None:
    payload = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload,
        [
            _finding(file_path=".agents/skills/x/SKILL.md"),
            _finding(file_path="b/.agents/skills/y/SKILL.md"),
            _finding(file_path="src/a.py"),
        ],
    )
    root = tmp_path / "guidance-head"
    _write_snapshot(root, ".agents/skills/x/SKILL.md")
    _write_snapshot(root, ".agents/skills/y/SKILL.md")

    buf = io.StringIO()
    with redirect_stdout(buf):
        code = prepare_grading_inputs.main(
            ["--surviving-findings", str(payload), "--snapshot-dir", str(root)]
        )

    assert code == 0
    entries = json.loads(buf.getvalue())["findings_to_grade"]
    base = root.as_posix()
    assert entries[0]["head_snapshot_path"] == f"{base}/.agents/skills/x/SKILL.md.head"
    assert entries[1]["head_snapshot_path"] == f"{base}/.agents/skills/y/SKILL.md.head"
    assert "head_snapshot_path" not in entries[2]


def test_missing_snapshot_dir_leaves_findings_unchanged(tmp_path: Path) -> None:
    payload = tmp_path / "surviving.json"
    _write_payload(payload, [_finding(file_path=".agents/skills/x/SKILL.md")])

    buf = io.StringIO()
    with redirect_stdout(buf):
        code = prepare_grading_inputs.main(
            [
                "--surviving-findings",
                str(payload),
                "--snapshot-dir",
                str(tmp_path / "missing"),
            ]
        )

    assert code == 0
    entry = json.loads(buf.getvalue())["findings_to_grade"][0]
    assert "head_snapshot_path" not in entry


def test_snapshot_lookup_prefers_exact_path_over_diff_stripped(tmp_path: Path) -> None:
    root = tmp_path / "guidance-head"
    _write_snapshot(root, "b/.agents/skills/x/SKILL.md")
    _write_snapshot(root, ".agents/skills/x/SKILL.md")

    assert (
        prepare_grading_inputs.head_snapshot_path(root, "b/.agents/skills/x/SKILL.md")
        == (root / "b/.agents/skills/x/SKILL.md.head").as_posix()
    )
    assert (
        prepare_grading_inputs.head_snapshot_path(root, "./.agents/skills/x/SKILL.md")
        == (root / ".agents/skills/x/SKILL.md.head").as_posix()
    )


@pytest.mark.parametrize("file_path", ["../escape", "/abs/SKILL.md", "a//b", "link/x"])
def test_unsafe_or_escaping_snapshot_lookups_return_none(
    tmp_path: Path, file_path: str
) -> None:
    root = tmp_path / "guidance-head"
    root.mkdir()
    outside = tmp_path / "outside"
    _write_snapshot(outside, "x")
    _write_snapshot(tmp_path, "escape")
    _write_snapshot(tmp_path, "a/b")
    (root / "link").symlink_to(outside)

    assert prepare_grading_inputs.head_snapshot_path(root, file_path) is None


def test_left_side_finding_carries_side_and_no_head_snapshot(tmp_path: Path) -> None:
    """A deleted-line finding is graded against the pre-PR file."""
    payload_path = tmp_path / "dedup" / "surviving_findings.json"
    _write_payload(
        payload_path,
        [
            _finding(extra={"side": "LEFT"}),
            _finding(file_path="src/b.py"),
        ],
    )

    code, out = _run(payload_path)

    assert code == 0
    left, right = out["findings_to_grade"]
    assert left["side"] == "LEFT"
    assert "head_snapshot_path" not in left
    assert "side" not in right
