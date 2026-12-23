"""Tests for apply_filter_decisions.py."""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import apply_filter_decisions as afd
import pytest

_ID_A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
_ID_B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
_ID_C = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"
_ID_PRIOR = "dddddddd-dddd-4ddd-8ddd-dddddddddddd"


def _finding(finding_id: str, skill_id: str, **extra: object) -> dict:
    return {
        "id": finding_id,
        "skill_id": skill_id,
        "triggered_by": ["always"],
        "file_path": "src/app.py",
        "line_range": [10, 12],
        "problem_summary": f"Problem from {skill_id}.",
        "problem_details": "Details.",
        "action": "Fix it.\n\n[//]: # (faire-review-marker)",
        "description": "Rendered description.",
        "confidence": 0.7,
        "severity": 0.5,
        **extra,
    }


_A = _finding(_ID_A, "review-logic-correctness", severity=0.9)
_B = _finding(_ID_B, "cursor_review", confidence=0.9)
_C = {
    "id": _ID_C,
    "skill_id": "secret-review",
    "triggered_by": ["always"],
    "file_path": "src/other.py",
    "line_range": [3, 3],
    "description": "Legacy finding with only a description.",
    "confidence": 0.6,
    "severity": 0.4,
}
_PRIOR_THRESHOLD = {**_finding(_ID_PRIOR, "x"), "filter_reason": "low_score"}
_PRIOR_GRADER = {
    **_finding(_ID_PRIOR, "x"),
    "grading_outcome": "filtered_grader",
    "grader_reason": "Not grounded.",
}


def _write(path: Path, payload: object) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=4), encoding="utf-8")
    return path


def _run(
    tmp_path: Path,
    stage: str,
    *,
    surviving: list[dict],
    filtered: list[dict],
    decisions: object,
    skills: object | None = None,
) -> dict:
    selected = (
        _write(tmp_path / "in" / "selected_skills_merged.json", skills)
        if skills is not None
        else None
    )
    return afd.run(
        stage=stage,
        surviving_findings=_write(
            tmp_path / "in" / "surviving.json", {"findings": surviving}
        ),
        filtered_findings=_write(
            tmp_path / "in" / "filtered.json", {"findings": filtered}
        ),
        decisions=_write(tmp_path / "in" / "decisions.json", decisions),
        surviving_out=tmp_path / "out" / "surviving_findings.json",
        filtered_out=tmp_path / "out" / "filtered_findings.json",
        selected_skills=selected,
    )


def _out(tmp_path: Path, name: str) -> list[dict]:
    path = tmp_path / "out" / f"{name}_findings.json"
    return json.loads(path.read_text(encoding="utf-8"))["findings"]


_SKILLS = {"merged_skills": [{"id": "review-logic-correctness"}, {"id": "y"}]}


# --- dedup -------------------------------------------------------------------


def test_dedup_no_changes_passes_findings_through(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B],
        filtered=[_PRIOR_THRESHOLD],
        decisions={"suppressed": [], "canonical_edits": []},
    )

    assert result == {
        "surviving_count": 2,
        "dedup_filtered_count": 0,
        "total_filtered_count": 1,
    }
    # Byte-for-byte copy of the input when nothing changed.
    assert (tmp_path / "out" / "surviving_findings.json").read_text() == (
        tmp_path / "in" / "surviving.json"
    ).read_text()
    # Carry-forward: threshold drops get the dedup stage's bucket.
    assert _out(tmp_path, "filtered") == [
        {**_PRIOR_THRESHOLD, "grading_outcome": "filtered_threshold"}
    ]


def test_dedup_empty_decisions_object_means_no_changes(tmp_path: Path) -> None:
    result = _run(tmp_path, "dedup", surviving=[_A], filtered=[], decisions={})

    assert result["surviving_count"] == 1
    assert _out(tmp_path, "surviving") == [_A]


def test_dedup_suppression_with_canonical_text_edit(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_THRESHOLD],
        decisions={
            "suppressed": [
                {
                    "id": _ID_B,
                    "dedup_reason": "Same missing null check.",
                    "dedup_canonical_id": _ID_A,
                }
            ],
            "canonical_edits": [
                {
                    "id": _ID_A,
                    "problem_summary": "Clearer summary.",
                    "debug_reason": "Raised by 2 findings: logic, cursor_review.",
                }
            ],
        },
    )

    assert result == {
        "surviving_count": 2,
        "dedup_filtered_count": 1,
        "total_filtered_count": 2,
    }
    assert _out(tmp_path, "surviving") == [
        {
            **_A,
            "problem_summary": "Clearer summary.",
            "debug_reason": "Raised by 2 findings: logic, cursor_review.",
        },
        _C,
    ]
    assert _out(tmp_path, "filtered") == [
        {**_PRIOR_THRESHOLD, "grading_outcome": "filtered_threshold"},
        {
            **_B,
            "grading_outcome": "filtered_dedup",
            "dedup_reason": "Same missing null check.",
            "dedup_canonical_id": _ID_A,
        },
    ]


def test_dedup_existing_comment_match_has_no_canonical_pointer(
    tmp_path: Path,
) -> None:
    _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B],
        filtered=[],
        decisions={
            "suppressed": [{"id": _ID_A, "dedup_reason": "Matches PR comment."}]
        },
    )

    (dropped,) = _out(tmp_path, "filtered")
    assert dropped["id"] == _ID_A
    assert dropped["grading_outcome"] == "filtered_dedup"
    assert "dedup_canonical_id" not in dropped
    assert _out(tmp_path, "surviving") == [_B]


def test_dedup_keeps_deleted_line_side(tmp_path: Path) -> None:
    deleted_a = {**_A, "side": "LEFT"}
    deleted_b = {**_B, "side": "LEFT"}

    _run(
        tmp_path,
        "dedup",
        surviving=[deleted_a, deleted_b],
        filtered=[],
        decisions={
            "suppressed": [
                {
                    "id": _ID_B,
                    "dedup_reason": "Same removed guard.",
                    "dedup_canonical_id": _ID_A,
                }
            ],
            "canonical_edits": [{"id": _ID_A, "problem_summary": "Merged."}],
        },
    )

    assert _out(tmp_path, "surviving") == [{**deleted_a, "problem_summary": "Merged."}]
    (dropped,) = _out(tmp_path, "filtered")
    assert dropped["side"] == "LEFT"


def test_dedup_suppressed_findings_keep_input_order(tmp_path: Path) -> None:
    _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B, _C],
        filtered=[],
        decisions={
            "suppressed": [
                {"id": _ID_C, "dedup_reason": "r", "dedup_canonical_id": _ID_A},
                {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_A},
            ]
        },
    )

    assert [f["id"] for f in _out(tmp_path, "filtered")] == [_ID_B, _ID_C]


def test_dedup_edit_keeps_hidden_action_line(tmp_path: Path) -> None:
    _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B],
        filtered=[],
        decisions={
            "suppressed": [
                {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_A}
            ],
            "canonical_edits": [{"id": _ID_A, "action": "Better fix."}],
        },
    )

    (canonical,) = _out(tmp_path, "surviving")
    assert canonical["action"] == "Better fix.\n\n[//]: # (faire-review-marker)"


@pytest.mark.parametrize(
    ("decisions", "message"),
    [
        (
            {"suppressed": [{"id": "nope", "dedup_reason": "r"}]},
            "not in the surviving input",
        ),
        (
            {"suppressed": [{"id": _ID_PRIOR, "dedup_reason": "r"}]},
            "not in the surviving input",
        ),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r"},
                    {"id": _ID_B, "dedup_reason": "r"},
                ]
            },
            "suppressed twice",
        ),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_A},
                    {"id": _ID_A, "dedup_reason": "r", "dedup_canonical_id": _ID_C},
                ]
            },
            "must survive",
        ),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": ""}
                ]
            },
            "non-empty string",
        ),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r", "grading_outcome": "x"}
                ]
            },
            "unknown keys",
        ),
        ({"suppressed": [{"id": _ID_B}]}, "missing `dedup_reason`"),
        ({"canonical_edits": [{"id": _ID_A, "action": "x"}]}, "only a canonical"),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_A}
                ],
                "canonical_edits": [{"id": _ID_A, "description": "x"}],
            },
            "edits `description`",
        ),
        (
            {
                "suppressed": [
                    {"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_C}
                ],
                "canonical_edits": [{"id": _ID_C, "problem_summary": "x"}],
            },
            "has only `description`",
        ),
        ({"suppressed": {}}, "must be a list"),
        ({"merged_from_ids": []}, "unknown keys"),
    ],
)
def test_dedup_invalid_decisions_fail_open(
    tmp_path: Path, caplog: pytest.LogCaptureFixture, decisions: dict, message: str
) -> None:
    result = _run(
        tmp_path,
        "dedup",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_THRESHOLD],
        decisions=decisions,
    )

    assert result == {
        "surviving_count": 3,
        "dedup_filtered_count": 0,
        "total_filtered_count": 1,
    }
    assert (tmp_path / "out" / "surviving_findings.json").read_bytes() == (
        tmp_path / "in" / "surviving.json"
    ).read_bytes()
    assert _out(tmp_path, "filtered") == [
        {**_PRIOR_THRESHOLD, "grading_outcome": "filtered_threshold"}
    ]
    assert "failing open" in caplog.text
    assert message in caplog.text


# --- conflict ----------------------------------------------------------------


def test_conflict_no_changes_writes_verbatim_copies(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B],
        filtered=[_PRIOR_GRADER],
        decisions={
            "skill_contraventions": [],
            "conflict_suppressions": [],
            "malformed_output": False,
        },
        skills=_SKILLS,
    )

    assert result == {
        "surviving_count": 2,
        "skill_contravention_filtered_count": 0,
        "conflict_suppressed_count": 0,
        "total_filtered_count": 1,
        "malformed_output": False,
    }
    for name in ("surviving", "filtered"):
        assert (tmp_path / "out" / f"{name}_findings.json").read_text() == (
            tmp_path / "in" / f"{name}.json"
        ).read_text()


def test_conflict_cluster_with_annotations(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_GRADER],
        decisions={
            "conflict_suppressions": [
                {
                    "id": _ID_C,
                    "conflict_winner_id": _ID_B,
                    "conflict_reason": "Lower confidence.",
                    "annotation_summary": "Make it a singleton.",
                },
                {
                    "id": _ID_A,
                    "conflict_winner_id": _ID_B,
                    "conflict_reason": "Lower confidence.",
                    "annotation_summary": "Inject it.",
                },
            ]
        },
        skills=_SKILLS,
    )

    assert result["surviving_count"] == 1
    assert result["conflict_suppressed_count"] == 2
    assert result["total_filtered_count"] == 3
    assert _out(tmp_path, "surviving") == [
        {
            **_B,
            "conflict_annotations": [
                {"id": _ID_A, "skill_id": _A["skill_id"], "summary": "Inject it."},
                {
                    "id": _ID_C,
                    "skill_id": _C["skill_id"],
                    "summary": "Make it a singleton.",
                },
            ],
        }
    ]
    prior, first, second = _out(tmp_path, "filtered")
    assert prior == _PRIOR_GRADER
    assert first == {
        **_A,
        "grading_outcome": "conflict_suppressed",
        "conflict_winner_skill_id": _B["skill_id"],
        "conflict_winner_id": _ID_B,
        "conflict_reason": "Lower confidence.",
    }
    assert second["id"] == _ID_C


def test_conflict_skill_contravention_before_conflict_entries(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_GRADER],
        decisions={
            "skill_contraventions": [
                {
                    "id": _ID_C,
                    "contravened_skill_id": "review-logic-correctness",
                    "skill_contravention_reason": "Skill forbids this fix.",
                }
            ],
            "conflict_suppressions": [
                {
                    "id": _ID_A,
                    "conflict_winner_id": _ID_B,
                    "conflict_reason": "r",
                    "annotation_summary": "s",
                }
            ],
        },
        skills=_SKILLS,
    )

    assert result["skill_contravention_filtered_count"] == 1
    assert result["conflict_suppressed_count"] == 1
    filtered = _out(tmp_path, "filtered")
    assert [f["id"] for f in filtered] == [_ID_PRIOR, _ID_C, _ID_A]
    assert filtered[1] == {
        **_C,
        "grading_outcome": "filtered_skill_contravention",
        "contravened_skill_id": "review-logic-correctness",
        "skill_contravention_reason": "Skill forbids this fix.",
    }
    assert [f["id"] for f in _out(tmp_path, "surviving")] == [_ID_B]


def test_conflict_pass_through_findings_have_no_annotations(tmp_path: Path) -> None:
    _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B, _C],
        filtered=[],
        decisions={
            "skill_contraventions": [
                {
                    "id": _ID_A,
                    "contravened_skill_id": "y",
                    "skill_contravention_reason": "r",
                }
            ]
        },
        skills=_SKILLS,
    )

    assert _out(tmp_path, "surviving") == [_B, _C]


def test_conflict_malformed_output_copies_inputs(tmp_path: Path) -> None:
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A],
        filtered=[_PRIOR_GRADER],
        decisions={"malformed_output": True},
    )

    assert result["malformed_output"] is True
    assert result["surviving_count"] == 1
    assert _out(tmp_path, "surviving") == [_A]


_LOSER = {
    "id": _ID_A,
    "conflict_winner_id": _ID_B,
    "conflict_reason": "r",
    "annotation_summary": "s",
}
_CONTRAVENTION = {
    "id": _ID_A,
    "contravened_skill_id": "y",
    "skill_contravention_reason": "r",
}


@pytest.mark.parametrize(
    ("decisions", "skills", "message"),
    [
        (
            {"conflict_suppressions": [{**_LOSER, "id": "nope"}]},
            _SKILLS,
            "not in the surviving input",
        ),
        (
            {"conflict_suppressions": [{**_LOSER, "conflict_winner_id": "nope"}]},
            _SKILLS,
            "not in the surviving input",
        ),
        (
            {"conflict_suppressions": [{**_LOSER, "conflict_winner_id": _ID_A}]},
            _SKILLS,
            "its own id",
        ),
        (
            {
                "skill_contraventions": [_CONTRAVENTION],
                "conflict_suppressions": [_LOSER],
            },
            _SKILLS,
            "suppressed twice",
        ),
        (
            {
                "skill_contraventions": [{**_CONTRAVENTION, "id": _ID_B}],
                "conflict_suppressions": [_LOSER],
            },
            _SKILLS,
            "must survive",
        ),
        (
            {"skill_contraventions": [{**_CONTRAVENTION, "contravened_skill_id": "z"}]},
            _SKILLS,
            "not a selected skill",
        ),
        (
            {"conflict_suppressions": [_LOSER], "malformed_output": True},
            _SKILLS,
            "malformed_output",
        ),
        (
            {"conflict_suppressions": [{**_LOSER, "conflict_winner_skill_id": "x"}]},
            _SKILLS,
            "unknown keys",
        ),
        (
            {
                "conflict_suppressions": [
                    {k: v for k, v in _LOSER.items() if k != "annotation_summary"}
                ]
            },
            _SKILLS,
            "missing `annotation_summary`",
        ),
    ],
)
def test_conflict_invalid_decisions_fail_open(
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
    decisions: dict,
    skills: object,
    message: str,
) -> None:
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_GRADER],
        decisions=decisions,
        skills=skills,
    )

    assert result == {
        "surviving_count": 3,
        "skill_contravention_filtered_count": 0,
        "conflict_suppressed_count": 0,
        "total_filtered_count": 1,
        "malformed_output": True,
    }
    _assert_verbatim_copies(tmp_path)
    assert "failing open" in caplog.text
    assert message in caplog.text


def test_conflict_missing_manifest_drops_only_contraventions(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    """The prompt fails open for skill contravention only; conflicts still apply."""
    result = _run(
        tmp_path,
        "conflict",
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_GRADER],
        decisions={
            "skill_contraventions": [{**_CONTRAVENTION, "id": _ID_C}],
            "conflict_suppressions": [_LOSER],
        },
        skills=None,
    )

    assert result == {
        "surviving_count": 2,
        "skill_contravention_filtered_count": 0,
        "conflict_suppressed_count": 1,
        "total_filtered_count": 2,
        "malformed_output": False,
    }
    assert [f["id"] for f in _out(tmp_path, "surviving")] == [_ID_B, _ID_C]
    filtered = _out(tmp_path, "filtered")
    assert [f.get("grading_outcome") for f in filtered] == [
        "filtered_grader",
        "conflict_suppressed",
    ]
    assert "ignoring 1 skill_contraventions" in caplog.text


def _assert_verbatim_copies(tmp_path: Path) -> None:
    for src, out in (("surviving", "surviving"), ("filtered", "filtered")):
        assert (tmp_path / "out" / f"{out}_findings.json").read_bytes() == (
            tmp_path / "in" / f"{src}.json"
        ).read_bytes()


@pytest.mark.parametrize("content", [None, "not json", "[]"])
def test_conflict_unreadable_decisions_file_fails_open(
    tmp_path: Path, content: str | None
) -> None:
    decisions = tmp_path / "in" / "decisions.json"
    if content is not None:
        decisions.parent.mkdir(parents=True, exist_ok=True)
        decisions.write_text(content, encoding="utf-8")
    result = afd.run(
        stage="conflict",
        surviving_findings=_write(
            tmp_path / "in" / "surviving.json", {"findings": [_A]}
        ),
        filtered_findings=_write(
            tmp_path / "in" / "filtered.json", {"findings": [_PRIOR_GRADER]}
        ),
        decisions=decisions,
        surviving_out=tmp_path / "out" / "surviving_findings.json",
        filtered_out=tmp_path / "out" / "filtered_findings.json",
        selected_skills=None,
    )

    assert result["malformed_output"] is True
    _assert_verbatim_copies(tmp_path)


@pytest.mark.parametrize(
    ("stage", "apply_fn"), [("dedup", "_apply_dedup"), ("conflict", "_apply_conflict")]
)
def test_unexpected_error_fails_open(
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
    monkeypatch: pytest.MonkeyPatch,
    stage: str,
    apply_fn: str,
) -> None:
    """A bug in applying valid decisions must not stop the review either."""

    def boom(**_: object) -> None:
        raise KeyError("unexpected_field")

    monkeypatch.setattr(afd, apply_fn, boom)
    decisions = (
        {"suppressed": [], "canonical_edits": []}
        if stage == "dedup"
        else {"skill_contraventions": [], "conflict_suppressions": []}
    )
    result = _run(
        tmp_path,
        stage,
        surviving=[_A, _B, _C],
        filtered=[_PRIOR_GRADER],
        decisions=decisions,
        skills=_SKILLS,
    )

    assert result["surviving_count"] == 3
    assert (tmp_path / "out" / "surviving_findings.json").read_bytes() == (
        tmp_path / "in" / "surviving.json"
    ).read_bytes()
    if stage == "conflict":
        assert result["malformed_output"] is True
        _assert_verbatim_copies(tmp_path)
    assert f"unexpected error applying {stage} decisions" in caplog.text
    assert "failing open" in caplog.text
    assert "KeyError: 'unexpected_field'" in caplog.text  # traceback is logged


def test_main_fails_open_on_unexpected_error(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    def boom(**_: object) -> None:
        raise TypeError("bad shape")

    monkeypatch.setattr(afd, "_apply_dedup", boom)

    assert afd.main(_cli_args(tmp_path, {"suppressed": []})) == 0
    assert (tmp_path / "out" / "surviving_findings.json").read_bytes() == (
        tmp_path / "in" / "s.json"
    ).read_bytes()


# --- CLI -----------------------------------------------------------------------


def _cli_args(tmp_path: Path, decisions: object) -> list[str]:
    return [
        "--stage",
        "dedup",
        "--surviving-findings",
        str(_write(tmp_path / "in" / "s.json", {"findings": [_A, _B]})),
        "--filtered-findings",
        str(_write(tmp_path / "in" / "f.json", {"findings": []})),
        "--decisions",
        str(_write(tmp_path / "in" / "d.json", decisions)),
        "--surviving-out",
        str(tmp_path / "out" / "surviving_findings.json"),
        "--filtered-out",
        str(tmp_path / "out" / "filtered_findings.json"),
    ]


def test_main_prints_summary(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    decisions = {
        "suppressed": [{"id": _ID_B, "dedup_reason": "r", "dedup_canonical_id": _ID_A}]
    }

    assert afd.main(_cli_args(tmp_path, decisions)) == 0
    assert json.loads(capsys.readouterr().out) == {
        "surviving_count": 1,
        "dedup_filtered_count": 1,
        "total_filtered_count": 1,
    }


def test_main_fails_open_on_invalid_decisions(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    decisions = {"suppressed": [{"id": "nope", "dedup_reason": "r"}]}

    assert afd.main(_cli_args(tmp_path, decisions)) == 0
    assert "invalid dedup decisions" in caplog.text
    assert "'nope'" in caplog.text


def test_main_fails_open_on_missing_decisions_file(tmp_path: Path) -> None:
    args = _cli_args(tmp_path, {})
    (tmp_path / "in" / "d.json").unlink()

    assert afd.main(args) == 0
    assert (tmp_path / "out" / "surviving_findings.json").read_bytes() == (
        tmp_path / "in" / "s.json"
    ).read_bytes()


def test_main_exits_1_on_malformed_findings_file(tmp_path: Path) -> None:
    args = _cli_args(tmp_path, {})
    (tmp_path / "in" / "s.json").write_text("not json", encoding="utf-8")

    assert afd.main(args) == 1
    assert not (tmp_path / "out").exists()


def test_script_entry_point_applies_conflict_and_contravention(
    tmp_path: Path,
) -> None:
    """Run the real file the `write_conflict_findings` step runs."""
    script = Path(afd.__file__).resolve()
    out = tmp_path / "out"
    decisions = {
        "skill_contraventions": [
            {
                "id": _ID_C,
                "contravened_skill_id": "y",
                "skill_contravention_reason": "Skill y forbids this.",
            }
        ],
        "conflict_suppressions": [
            {
                "id": _ID_A,
                "conflict_winner_id": _ID_B,
                "conflict_reason": "Lower confidence.",
                "annotation_summary": "Inject it.",
            }
        ],
        "malformed_output": False,
    }
    args = [
        "--stage",
        "conflict",
        "--surviving-findings",
        str(_write(tmp_path / "in" / "s.json", {"findings": [_A, _B, _C]})),
        "--filtered-findings",
        str(_write(tmp_path / "in" / "f.json", {"findings": [_PRIOR_GRADER]})),
        "--decisions",
        str(_write(tmp_path / "in" / "d.json", decisions)),
        "--selected-skills",
        str(_write(tmp_path / "in" / "skills.json", _SKILLS)),
        "--surviving-out",
        str(out / "surviving_findings.json"),
        "--filtered-out",
        str(out / "filtered_findings.json"),
    ]

    result = subprocess.run(
        [sys.executable, str(script), *args],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0, result.stderr
    assert json.loads(result.stdout) == {
        "surviving_count": 1,
        "skill_contravention_filtered_count": 1,
        "conflict_suppressed_count": 1,
        "total_filtered_count": 3,
        "malformed_output": False,
    }
    (winner,) = _out(tmp_path, "surviving")
    assert winner["id"] == _ID_B
    assert winner["conflict_annotations"] == [
        {"id": _ID_A, "skill_id": _A["skill_id"], "summary": "Inject it."}
    ]
    prior, contravened, loser = _out(tmp_path, "filtered")
    assert prior == _PRIOR_GRADER
    assert contravened["id"] == _ID_C
    assert contravened["grading_outcome"] == "filtered_skill_contravention"
    assert contravened["contravened_skill_id"] == "y"
    assert contravened["skill_contravention_reason"] == "Skill y forbids this."
    assert loser["id"] == _ID_A
    assert loser["grading_outcome"] == "conflict_suppressed"
    assert loser["conflict_winner_id"] == _ID_B
    assert loser["conflict_winner_skill_id"] == _B["skill_id"]
    assert loser["conflict_reason"] == "Lower confidence."
