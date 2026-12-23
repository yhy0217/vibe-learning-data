"""Tests for pass_through_empty_findings.py."""

from __future__ import annotations

import json
from pathlib import Path

import pass_through_empty_findings as ptef
import pytest

_THRESHOLD_DROP = {
    "id": "11111111-1111-4111-8111-111111111111",
    "skill_id": "review-logic-correctness",
    "triggered_by": ["always"],
    "file_path": "src/app.py",
    "line_range": [10, 12],
    "description": "Off-by-one in the loop bound.",
    "confidence": 0.6,
    "severity": 0.4,
    "filter_reason": "out_of_diff_range",
}
_GRADER_DROP = {
    **_THRESHOLD_DROP,
    "id": "22222222-2222-4222-8222-222222222222",
    "grading_outcome": "filtered_grader",
    "grader_reason": "Not grounded in the diff.",
}


def _write(path: Path, payload: object) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


def _run(tmp_path: Path, stage: str, surviving: object, filtered: object) -> dict:
    return ptef.run(
        stage=stage,
        surviving_findings=_write(tmp_path / "in" / "surviving.json", surviving),
        filtered_findings=_write(tmp_path / "in" / "filtered.json", filtered),
        surviving_out=tmp_path / "out" / "surviving_findings.json",
        filtered_out=tmp_path / "out" / "filtered_findings.json",
    )


def _read_out(tmp_path: Path, name: str) -> dict:
    return json.loads((tmp_path / "out" / name).read_text(encoding="utf-8"))


@pytest.mark.parametrize("stage", ptef.STAGES)
def test_empty_input_writes_empty_outputs(tmp_path: Path, stage: str) -> None:
    result = _run(tmp_path, stage, {"findings": []}, {"findings": []})

    assert result["surviving_count"] == 0
    assert result["total_filtered_count"] == 0
    assert _read_out(tmp_path, "surviving_findings.json") == {"findings": []}
    assert _read_out(tmp_path, "filtered_findings.json") == {"findings": []}


def test_dedup_carries_threshold_drops_as_filtered_threshold(tmp_path: Path) -> None:
    second = {**_THRESHOLD_DROP, "id": "33333333-3333-4333-8333-333333333333"}

    result = _run(
        tmp_path, "dedup", {"findings": []}, {"findings": [_THRESHOLD_DROP, second]}
    )

    assert result == {
        "surviving_count": 0,
        "dedup_filtered_count": 0,
        "total_filtered_count": 2,
    }
    assert _read_out(tmp_path, "surviving_findings.json") == {"findings": []}
    # Order and every original field are kept; only the bucket is added.
    assert _read_out(tmp_path, "filtered_findings.json") == {
        "findings": [
            {**_THRESHOLD_DROP, "grading_outcome": "filtered_threshold"},
            {**second, "grading_outcome": "filtered_threshold"},
        ]
    }


def test_conflict_copies_grading_filtered_verbatim(tmp_path: Path) -> None:
    filtered_in = tmp_path / "in" / "filtered.json"
    filtered_in.parent.mkdir(parents=True)
    # Odd spacing on purpose: the copy must be byte-for-byte.
    filtered_in.write_text(
        '{"findings":  [' + json.dumps(_GRADER_DROP) + "]}", encoding="utf-8"
    )

    result = ptef.run(
        stage="conflict",
        surviving_findings=_write(tmp_path / "in" / "surviving.json", {"findings": []}),
        filtered_findings=filtered_in,
        surviving_out=tmp_path / "out" / "surviving_findings.json",
        filtered_out=tmp_path / "out" / "filtered_findings.json",
    )

    assert result == {
        "surviving_count": 0,
        "skill_contravention_filtered_count": 0,
        "conflict_suppressed_count": 0,
        "total_filtered_count": 1,
        "malformed_output": False,
    }
    assert _read_out(tmp_path, "surviving_findings.json") == {"findings": []}
    assert (tmp_path / "out" / "filtered_findings.json").read_bytes() == (
        filtered_in.read_bytes()
    )


@pytest.mark.parametrize("stage", ptef.STAGES)
def test_rejects_non_empty_surviving_input(tmp_path: Path, stage: str) -> None:
    with pytest.raises(ValueError, match="requires 0 surviving findings"):
        _run(tmp_path, stage, {"findings": [_THRESHOLD_DROP]}, {"findings": []})

    assert not (tmp_path / "out").exists()


@pytest.mark.parametrize(
    "bad_text",
    ["not json", "[]", '{"findings": {}}', '{"findings": ["x"]}', "{}"],
)
def test_main_exits_1_on_malformed_filtered_input(
    tmp_path: Path, bad_text: str
) -> None:
    surviving = _write(tmp_path / "surviving.json", {"findings": []})
    filtered = tmp_path / "filtered.json"
    filtered.write_text(bad_text, encoding="utf-8")

    code = ptef.main(
        [
            "--stage",
            "dedup",
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--surviving-out",
            str(tmp_path / "out" / "s.json"),
            "--filtered-out",
            str(tmp_path / "out" / "f.json"),
        ]
    )

    assert code == 1
    assert not (tmp_path / "out").exists()


def test_main_exits_1_on_missing_input(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    code = ptef.main(
        [
            "--stage",
            "conflict",
            "--surviving-findings",
            str(tmp_path / "missing.json"),
            "--filtered-findings",
            str(tmp_path / "missing.json"),
            "--surviving-out",
            str(tmp_path / "out" / "s.json"),
            "--filtered-out",
            str(tmp_path / "out" / "f.json"),
        ]
    )

    assert code == 1
    assert capsys.readouterr().out == ""


def test_main_prints_summary(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    surviving = _write(tmp_path / "surviving.json", {"findings": []})
    filtered = _write(tmp_path / "filtered.json", {"findings": [_THRESHOLD_DROP]})

    code = ptef.main(
        [
            "--stage",
            "dedup",
            "--surviving-findings",
            str(surviving),
            "--filtered-findings",
            str(filtered),
            "--surviving-out",
            str(tmp_path / "out" / "s.json"),
            "--filtered-out",
            str(tmp_path / "out" / "f.json"),
        ]
    )

    assert code == 0
    assert json.loads(capsys.readouterr().out) == {
        "surviving_count": 0,
        "dedup_filtered_count": 0,
        "total_filtered_count": 1,
    }


def test_main_exits_2_on_unknown_stage(tmp_path: Path) -> None:
    with pytest.raises(SystemExit) as exc:
        ptef.main(
            [
                "--stage",
                "grading",
                "--surviving-findings",
                "a",
                "--filtered-findings",
                "b",
                "--surviving-out",
                "c",
                "--filtered-out",
                "d",
            ]
        )

    assert exc.value.code == 2
