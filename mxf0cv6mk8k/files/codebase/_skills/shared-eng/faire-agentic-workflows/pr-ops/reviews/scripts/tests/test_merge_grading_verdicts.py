"""Tests for merge_grading_verdicts.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import merge_grading_verdicts
import pytest


def _surviving_finding(
    *,
    skill_id: str = "skill/a",
    file_path: str = "src/a.py",
    line_range: tuple[int, int] = (10, 12),
    description: str = "desc",
    confidence: float = 0.8,
    severity: float = 0.7,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """A dedup-surviving finding (matches apply_dedup_filter's output shape)."""
    finding: dict[str, Any] = {
        "skill_id": skill_id,
        "triggered_by": ["always_review"],
        "file_path": file_path,
        "line_range": list(line_range),
        "description": description,
        "confidence": confidence,
        "severity": severity,
    }
    if extra:
        finding.update(extra)
    return finding


def _dedup_filtered_finding(
    outcome: str = "filtered_threshold",
    *,
    description: str = "filtered-desc",
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    finding: dict[str, Any] = {
        "skill_id": "skill/a",
        "triggered_by": ["always_review"],
        "file_path": "src/a.py",
        "line_range": [1, 1],
        "description": description,
        "confidence": 0.5,
        "severity": 0.4,
        "grading_outcome": outcome,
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


def _write_verdict(verdicts_dir: Path, idx: int, body: dict[str, Any]) -> Path:
    verdicts_dir.mkdir(parents=True, exist_ok=True)
    path = verdicts_dir / f"{idx}.json"
    path.write_text(json.dumps(body), encoding="utf-8")
    return path


def _setup(
    tmp_path: Path,
    *,
    surviving: list[dict[str, Any]],
    dedup_filtered: list[dict[str, Any]],
) -> tuple[Path, Path, Path, Path, Path]:
    surviving_path = tmp_path / "dedup" / "surviving_findings.json"
    filtered_path = tmp_path / "dedup" / "filtered_findings.json"
    verdicts_dir = tmp_path / "grading" / "verdicts"
    surviving_out = tmp_path / "grading" / "surviving_findings.json"
    filtered_out = tmp_path / "grading" / "filtered_findings.json"
    _write_payload(surviving_path, surviving)
    _write_payload(filtered_path, dedup_filtered)
    return surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out


def _run(
    surviving_path: Path,
    filtered_path: Path,
    verdicts_dir: Path,
    surviving_out: Path,
    filtered_out: Path,
) -> tuple[int, dict[str, Any]]:
    argv = [
        "--surviving-findings",
        str(surviving_path),
        "--filtered-findings",
        str(filtered_path),
        "--verdicts-dir",
        str(verdicts_dir),
        "--surviving-out",
        str(surviving_out),
        "--filtered-out",
        str(filtered_out),
    ]
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = merge_grading_verdicts.main(argv)
    stdout = buf.getvalue().strip()
    summary = json.loads(stdout) if stdout else {}
    return code, summary


def _read_findings(path: Path) -> list[dict[str, Any]]:
    return json.loads(path.read_text(encoding="utf-8"))["findings"]


# --------- accept path ---------


def test_accepted_finding_carries_outcome_and_reason(tmp_path: Path) -> None:
    """Q7 symmetric: accepts get grading_outcome=accepted_grader + grader_reason."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[_surviving_finding(description="real bug")],
        dedup_filtered=[],
    )
    _write_verdict(
        verdicts_dir,
        0,
        {"idx": 0, "accept": True, "grader_reason": "verified at lines 10-12"},
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary == {
        "surviving_count": 1,
        "grader_filtered_count": 0,
        "total_filtered_count": 0,
        "skipped_verdicts": 0,
        "missing_verdicts": 0,
    }
    surviving = _read_findings(surviving_out)
    assert len(surviving) == 1
    assert surviving[0]["grading_outcome"] == "accepted_grader"
    assert surviving[0]["grader_reason"] == "verified at lines 10-12"
    assert surviving[0]["description"] == "real bug"
    assert surviving[0]["skill_id"] == "skill/a"  # original metadata preserved


def test_description_is_rebuilt_from_fields_dedup_rewrote(tmp_path: Path) -> None:
    finding = _surviving_finding(description="**Problem:** Old summary.")
    finding["problem_summary"] = "New summary."
    finding["action"] = "Fix it."
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path, surviving=[finding], dedup_filtered=[]
    )
    _write_verdict(
        verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "verified"}
    )

    code, _ = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    [surviving] = _read_findings(surviving_out)
    assert surviving["description"] == (
        "**Problem:** New summary.\n\n**Suggested action:** Fix it."
    )


def test_rejected_finding_appended_to_filtered_with_reason(tmp_path: Path) -> None:
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[_surviving_finding(description="hallucinated")],
        dedup_filtered=[],
    )
    _write_verdict(
        verdicts_dir,
        0,
        {
            "idx": 0,
            "accept": False,
            "grader_reason": "code at lines 10-12 has been removed",
        },
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary == {
        "surviving_count": 0,
        "grader_filtered_count": 1,
        "total_filtered_count": 1,
        "skipped_verdicts": 0,
        "missing_verdicts": 0,
    }
    assert _read_findings(surviving_out) == []
    filtered = _read_findings(filtered_out)
    assert len(filtered) == 1
    assert filtered[0]["grading_outcome"] == "filtered_grader"
    assert filtered[0]["grader_reason"] == "code at lines 10-12 has been removed"


# --------- carry-forward ordering ---------


def test_filtered_carry_forward_ordering(tmp_path: Path) -> None:
    """filtered_threshold → filtered_dedup → filtered_grader (cumulative chain)."""
    threshold = _dedup_filtered_finding("filtered_threshold", description="th")
    dedup = _dedup_filtered_finding(
        "filtered_dedup", description="dd", extra={"dedup_reason": "dup of X"}
    )
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[threshold, dedup],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    _write_verdict(
        verdicts_dir, 1, {"idx": 1, "accept": False, "grader_reason": "non-actionable"}
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    filtered = _read_findings(filtered_out)
    assert [f["grading_outcome"] for f in filtered] == [
        "filtered_threshold",
        "filtered_dedup",
        "filtered_grader",
    ]
    assert summary["total_filtered_count"] == 3
    assert summary["grader_filtered_count"] == 1


def test_dedup_filtered_entries_pass_through_unchanged(tmp_path: Path) -> None:
    threshold = _dedup_filtered_finding("filtered_threshold", description="th")
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[],
        dedup_filtered=[threshold],
    )

    code, _ = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    filtered = _read_findings(filtered_out)
    assert filtered == [threshold]


# --------- fail-open paths ---------


def test_missing_verdict_fails_open_to_accept(tmp_path: Path) -> None:
    """Missing verdict → fail-open accept; counted under `missing_verdicts`."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    # Only verdict for idx=0; idx=1 has no verdict
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    surviving = _read_findings(surviving_out)
    assert len(surviving) == 2
    assert surviving[1]["description"] == "g2"
    assert surviving[1]["grading_outcome"] == "accepted_grader"
    assert "failed open" in surviving[1]["grader_reason"]
    # `skipped_verdicts` only counts files that were present but unusable;
    # `missing_verdicts` separately counts findings whose verdict file was
    # never written. The split lets downstream alarms distinguish the two.
    assert summary["skipped_verdicts"] == 0
    assert summary["missing_verdicts"] == 1


def test_malformed_verdict_fails_open_and_is_counted(tmp_path: Path) -> None:
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    # Malformed: not JSON
    (verdicts_dir / "1.json").write_text("not-json-at-all", encoding="utf-8")

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["skipped_verdicts"] == 1
    surviving = _read_findings(surviving_out)
    assert len(surviving) == 2
    assert surviving[1]["grader_reason"] == merge_grading_verdicts.FAIL_OPEN_REASON


def test_accept_verdict_missing_grader_reason_is_skipped(tmp_path: Path) -> None:
    """Q7: rationale required on both sides — an accept without a reason is malformed."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    # idx=0 has a usable verdict so the run isn't a total collapse
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    _write_verdict(verdicts_dir, 1, {"idx": 1, "accept": True})

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["skipped_verdicts"] == 1
    surviving = _read_findings(surviving_out)
    assert len(surviving) == 2
    # idx=1 fails open
    assert surviving[1]["grader_reason"] == merge_grading_verdicts.FAIL_OPEN_REASON


def test_reject_verdict_missing_grader_reason_is_skipped(tmp_path: Path) -> None:
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    _write_verdict(verdicts_dir, 1, {"idx": 1, "accept": False})

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["skipped_verdicts"] == 1
    # idx=1 fails open since the reject was unparseable
    surviving = _read_findings(surviving_out)
    assert len(surviving) == 2


def test_unknown_idx_in_verdict_is_skipped(tmp_path: Path) -> None:
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[_surviving_finding(description="g1")],
        dedup_filtered=[],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    _write_verdict(
        verdicts_dir, 99, {"idx": 99, "accept": True, "grader_reason": "stale"}
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["skipped_verdicts"] == 1


def test_non_bool_accept_is_skipped(tmp_path: Path) -> None:
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    # Truthy but not a real bool — the parser must reject this
    _write_verdict(verdicts_dir, 1, {"idx": 1, "accept": "true", "grader_reason": "x"})

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["skipped_verdicts"] == 1


# --------- metrics-only behavior on bad grader output ---------


def test_all_verdicts_unparseable_succeeds_with_metrics(tmp_path: Path) -> None:
    """Every verdict file present but malformed → all fail open, run succeeds.

    The script does not exit non-zero on "the grader looks fully broken" —
    that's the monitoring layer's job, watching `skipped_verdicts` /
    `missing_verdicts` from the summary.
    """
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    verdicts_dir.mkdir(parents=True, exist_ok=True)
    (verdicts_dir / "0.json").write_text("garbage", encoding="utf-8")
    (verdicts_dir / "1.json").write_text("also-garbage", encoding="utf-8")

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["surviving_count"] == 2
    # `skipped_verdicts` counts unusable verdict *files* (a grader-quality signal).
    # `missing_verdicts` counts findings that fail-opened (the alarm signal).
    # Both fire here: 2 files were skipped AND 2 findings fell through.
    assert summary["skipped_verdicts"] == 2
    assert summary["missing_verdicts"] == 2
    surviving = _read_findings(surviving_out)
    assert all(
        s["grader_reason"] == merge_grading_verdicts.FAIL_OPEN_REASON for s in surviving
    )


def test_no_verdict_files_at_all_succeeds_with_missing_count(tmp_path: Path) -> None:
    """Verdicts dir empty + findings to grade → all fail open, missing_verdicts==N."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
        ],
        dedup_filtered=[],
    )
    verdicts_dir.mkdir(parents=True, exist_ok=True)

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["surviving_count"] == 2
    assert summary["skipped_verdicts"] == 0
    assert summary["missing_verdicts"] == 2


def test_empty_surviving_emits_zeroed_metrics(tmp_path: Path) -> None:
    """Empty dedup-surviving list still produces a clean summary."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[],
        dedup_filtered=[_dedup_filtered_finding("filtered_threshold")],
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )
    assert code == 0
    assert summary == {
        "surviving_count": 0,
        "grader_filtered_count": 0,
        "total_filtered_count": 1,
        "skipped_verdicts": 0,
        "missing_verdicts": 0,
    }


def test_mixed_verdicts_split_skipped_and_missing_counts(tmp_path: Path) -> None:
    """`skipped_verdicts` (files unusable) and `missing_verdicts` (findings
    fail-opened) measure different things; they overlap when an unusable
    file would otherwise have been the verdict for a surviving finding."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[
            _surviving_finding(description="g1"),
            _surviving_finding(description="g2"),
            _surviving_finding(description="g3"),
        ],
        dedup_filtered=[],
    )
    _write_verdict(verdicts_dir, 0, {"idx": 0, "accept": True, "grader_reason": "good"})
    (verdicts_dir / "1.json").write_text("garbage", encoding="utf-8")
    # idx=2 has no verdict at all

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    # One unusable file (idx=1) → skipped=1.
    # Two findings fail-opened (idx=1 and idx=2) → missing=2.
    assert summary["skipped_verdicts"] == 1
    assert summary["missing_verdicts"] == 2
    assert summary["surviving_count"] == 3


# --------- duplicate verdicts ---------


def test_duplicate_idx_last_wins(tmp_path: Path) -> None:
    """Lexicographic filename order: later filename wins for the same idx."""
    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[_surviving_finding(description="g1")],
        dedup_filtered=[],
    )
    verdicts_dir.mkdir(parents=True, exist_ok=True)
    (verdicts_dir / "0a.json").write_text(
        json.dumps({"idx": 0, "accept": True, "grader_reason": "first"}),
        encoding="utf-8",
    )
    (verdicts_dir / "0b.json").write_text(
        json.dumps({"idx": 0, "accept": False, "grader_reason": "second"}),
        encoding="utf-8",
    )

    code, summary = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )

    assert code == 0
    assert summary["surviving_count"] == 0
    assert summary["grader_filtered_count"] == 1
    filtered = _read_findings(filtered_out)
    assert filtered[0]["grader_reason"] == "second"


# --------- input validation ---------


def test_missing_required_dedup_input_returns_error(tmp_path: Path) -> None:
    surviving_path = tmp_path / "missing.json"
    filtered_path = tmp_path / "dedup" / "filtered_findings.json"
    _write_payload(filtered_path, [])
    verdicts_dir = tmp_path / "grading" / "verdicts"
    surviving_out = tmp_path / "grading" / "surviving_findings.json"
    filtered_out = tmp_path / "grading" / "filtered_findings.json"

    code, _ = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )
    assert code == 1


def test_cli_requires_all_args() -> None:
    with pytest.raises(SystemExit) as exc:
        merge_grading_verdicts.main([])
    assert exc.value.code == 2


# --------- canonical Finding `id` propagation (PRD: Code Review Canonical Finding ID) ---------


def test_finding_id_preserved_verbatim_through_merge(tmp_path: Path) -> None:
    """Regression: the canonical `id` minted by `apply_threshold_filter` must
    survive `merge_grading_verdicts` verbatim — across all four routings:
    accepted-grader, fail-open accepted, grader-rejected, and dedup-filtered
    carry-forward. The merge already copies original Finding fields verbatim;
    this test locks that contract so a future refactor cannot silently strip
    `id`."""
    accepted_id = "id-accepted-0001"
    fail_open_id = "id-fail-open-0002"
    rejected_id = "id-rejected-0003"
    dedup_filtered_id = "id-dedup-filt-0004"
    threshold_filtered_id = "id-threshold-filt-0005"

    accepted = _surviving_finding(
        description="real bug",
        extra={"id": accepted_id},
    )
    fail_open = _surviving_finding(
        file_path="src/b.py",
        description="will fail open",
        extra={"id": fail_open_id},
    )
    rejected = _surviving_finding(
        file_path="src/c.py",
        description="will be rejected",
        extra={"id": rejected_id},
    )
    dedup_filt = _dedup_filtered_finding(
        "filtered_dedup",
        description="dedup-suppressed",
        extra={"id": dedup_filtered_id},
    )
    threshold_filt = _dedup_filtered_finding(
        "filtered_threshold",
        description="threshold-suppressed",
        extra={"id": threshold_filtered_id},
    )

    surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out = _setup(
        tmp_path,
        surviving=[accepted, fail_open, rejected],
        dedup_filtered=[threshold_filt, dedup_filt],
    )
    _write_verdict(
        verdicts_dir,
        0,
        {"idx": 0, "accept": True, "grader_reason": "verified"},
    )
    # idx=1 has no verdict → fails open to accepted_grader
    _write_verdict(
        verdicts_dir,
        2,
        {"idx": 2, "accept": False, "grader_reason": "false positive"},
    )

    code, _ = _run(
        surviving_path, filtered_path, verdicts_dir, surviving_out, filtered_out
    )
    assert code == 0

    surviving_out_findings = _read_findings(surviving_out)
    filtered_out_findings = _read_findings(filtered_out)

    surviving_ids = {f["id"] for f in surviving_out_findings}
    filtered_ids = [f["id"] for f in filtered_out_findings]

    assert surviving_ids == {accepted_id, fail_open_id}
    # Carry-forward order is dedup_filtered → grader_rejections.
    assert filtered_ids == [threshold_filtered_id, dedup_filtered_id, rejected_id]
