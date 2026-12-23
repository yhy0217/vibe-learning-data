"""Tests for compute_conflict_metrics.py."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import compute_conflict_metrics
import pytest


def _stdout_summary(capsys: pytest.CaptureFixture[str]) -> dict[str, Any]:
    captured = capsys.readouterr()
    return json.loads(captured.out)


def _filtered_finding(
    *,
    skill_id: str = "skill/a",
    grading_outcome: str = "conflict_suppressed",
    conflict_winner_skill_id: str | None = "skill/b",
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Construct a filtered finding entry mirroring conflict/filtered_findings.json shape."""
    finding: dict[str, Any] = {
        "skill_id": skill_id,
        "triggered_by": ["always_review"],
        "file_path": "src/a.py",
        "line_range": [1, 1],
        "description": "desc",
        "confidence": 0.5,
        "severity": 0.4,
        "grading_outcome": grading_outcome,
    }
    if (
        conflict_winner_skill_id is not None
        and grading_outcome == "conflict_suppressed"
    ):
        finding["conflict_winner_skill_id"] = conflict_winner_skill_id
        finding["conflict_reason"] = "opposing recommendation lost on confidence"
    if extra:
        finding.update(extra)
    return finding


def _write_payload(path: Path, findings: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"findings": findings}, indent=2) + "\n",
        encoding="utf-8",
    )


def _run(filtered_path: Path, metrics_out: Path) -> int:
    argv = [
        "--filtered-findings",
        str(filtered_path),
        "--metrics-out",
        str(metrics_out),
    ]
    return compute_conflict_metrics.main(argv)


def _read_metrics(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


# --------- empty artifact ---------


def test_empty_filtered_findings_emits_zeroed_metrics(tmp_path: Path) -> None:
    """Empty artifact → well-formed JSON with zero counts and zero clusters.

    The orchestrator's downstream observability layer needs a file to read
    even on PRs with no Conflicts, so a missing file is not acceptable.
    """
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(filtered_path, [])

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics == {
        "skill_pair_counts": {},
        "total_suppressed": 0,
        "cluster_count": 0,
    }


# --------- single conflict ---------


def test_single_two_skill_conflict_keyed_by_sorted_pair(tmp_path: Path) -> None:
    """One A-vs-B conflict → key is `<min>|<max>`; total=1; cluster=1."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            _filtered_finding(
                skill_id="skill/b",
                conflict_winner_skill_id="skill/a",
            ),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    assert _read_metrics(metrics_out) == {
        "skill_pair_counts": {"skill/a|skill/b": 1},
        "total_suppressed": 1,
        "cluster_count": 1,
    }


# --------- direction-agnostic key normalization ---------


def test_direction_agnostic_keys_aggregate(tmp_path: Path) -> None:
    """A-wins-vs-B and B-wins-vs-A on different clusters both bucket to "skill/a|skill/b"."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            # cluster 1: A wins, B loses → pair key "skill/a|skill/b"
            _filtered_finding(skill_id="skill/b", conflict_winner_skill_id="skill/a"),
            # cluster 2: B wins, A loses → pair key still "skill/a|skill/b"
            _filtered_finding(skill_id="skill/a", conflict_winner_skill_id="skill/b"),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics["skill_pair_counts"] == {"skill/a|skill/b": 2}
    assert metrics["total_suppressed"] == 2
    assert metrics["cluster_count"] == 2  # two distinct winners (A, B)


# --------- same-skill conflict ---------


def test_same_skill_conflict_counts_as_self_pair(tmp_path: Path) -> None:
    """Same-skill conflict keys as `<skill>|<skill>` and is counted, not dropped."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            _filtered_finding(skill_id="skill/a", conflict_winner_skill_id="skill/a"),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics["skill_pair_counts"] == {"skill/a|skill/a": 1}
    assert metrics["total_suppressed"] == 1
    assert metrics["cluster_count"] == 1


# --------- N-way cluster ---------


def test_n_way_cluster_attributes_each_loser_to_same_winner(tmp_path: Path) -> None:
    """Winner=A, losers=B and C → A|B and A|C each count 1; cluster_count=1.

    AC: "Multiple suppressed Findings in a single Cluster all attribute to the
    same winner." We can't recover cluster identity from the filtered file
    alone, so cluster_count tracks distinct winner skill IDs.
    """
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            _filtered_finding(skill_id="skill/b", conflict_winner_skill_id="skill/a"),
            _filtered_finding(skill_id="skill/c", conflict_winner_skill_id="skill/a"),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics["skill_pair_counts"] == {
        "skill/a|skill/b": 1,
        "skill/a|skill/c": 1,
    }
    assert metrics["total_suppressed"] == 2
    assert metrics["cluster_count"] == 1


# --------- prior-stage entries are ignored ---------


def test_prior_stage_filtered_entries_are_ignored(tmp_path: Path) -> None:
    """Only `conflict_suppressed` entries contribute; prior outcomes carried
    forward by upstream stages must not be counted."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            _filtered_finding(
                skill_id="skill/x",
                grading_outcome="filtered_threshold",
                conflict_winner_skill_id=None,
            ),
            _filtered_finding(
                skill_id="skill/y",
                grading_outcome="filtered_dedup",
                conflict_winner_skill_id=None,
            ),
            _filtered_finding(
                skill_id="skill/z",
                grading_outcome="filtered_grader",
                conflict_winner_skill_id=None,
            ),
            _filtered_finding(
                skill_id="skill/b",
                conflict_winner_skill_id="skill/a",
            ),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics["skill_pair_counts"] == {"skill/a|skill/b": 1}
    assert metrics["total_suppressed"] == 1
    assert metrics["cluster_count"] == 1


# --------- fail-open / unusual data ---------


def test_missing_input_file_emits_empty_metrics(tmp_path: Path) -> None:
    """Missing input → counters-only fail-open; never exit 1 on unusual data.

    Aligns with the "metrics + external alerting over fail-loud" memory rule:
    the script's job is to emit counters, not gate the pipeline on suspicious
    upstream conditions.
    """
    filtered_path = tmp_path / "missing.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"

    assert _run(filtered_path, metrics_out) == 0
    assert _read_metrics(metrics_out) == {
        "skill_pair_counts": {},
        "total_suppressed": 0,
        "cluster_count": 0,
    }


def test_malformed_suppressed_entry_skipped_others_counted(tmp_path: Path) -> None:
    """A `conflict_suppressed` entry missing `skill_id` or `conflict_winner_skill_id`
    is unusable — it's skipped and well-formed entries still count."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    payload = [
        # well-formed
        _filtered_finding(skill_id="skill/b", conflict_winner_skill_id="skill/a"),
        # missing skill_id (loser unknown)
        {
            "grading_outcome": "conflict_suppressed",
            "conflict_winner_skill_id": "skill/a",
        },
        # missing conflict_winner_skill_id (winner unknown)
        {
            "skill_id": "skill/b",
            "grading_outcome": "conflict_suppressed",
        },
        # non-string skill ids
        {
            "skill_id": 42,
            "grading_outcome": "conflict_suppressed",
            "conflict_winner_skill_id": "skill/a",
        },
    ]
    _write_payload(filtered_path, payload)

    assert _run(filtered_path, metrics_out) == 0
    metrics = _read_metrics(metrics_out)
    assert metrics["skill_pair_counts"] == {"skill/a|skill/b": 1}
    assert metrics["total_suppressed"] == 1
    assert metrics["cluster_count"] == 1


def test_invalid_json_root_emits_empty_metrics(tmp_path: Path) -> None:
    """Malformed input file → fail-open empty metrics, no exit 1."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    filtered_path.parent.mkdir(parents=True, exist_ok=True)
    filtered_path.write_text("not json at all", encoding="utf-8")

    assert _run(filtered_path, metrics_out) == 0
    assert _read_metrics(metrics_out) == {
        "skill_pair_counts": {},
        "total_suppressed": 0,
        "cluster_count": 0,
    }


def test_non_list_findings_emits_empty_metrics(tmp_path: Path) -> None:
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    filtered_path.parent.mkdir(parents=True, exist_ok=True)
    filtered_path.write_text(json.dumps({"findings": "nope"}), encoding="utf-8")

    assert _run(filtered_path, metrics_out) == 0
    assert _read_metrics(metrics_out) == {
        "skill_pair_counts": {},
        "total_suppressed": 0,
        "cluster_count": 0,
    }


# --------- stdout summary / metrics_write_failed signal ---------


def test_stdout_summary_on_success(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    """Successful run prints metrics_write_failed=false plus core counters."""
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    metrics_out = tmp_path / "conflict" / "metrics.json"
    _write_payload(
        filtered_path,
        [
            _filtered_finding(skill_id="skill/b", conflict_winner_skill_id="skill/a"),
            _filtered_finding(skill_id="skill/c", conflict_winner_skill_id="skill/a"),
        ],
    )

    assert _run(filtered_path, metrics_out) == 0
    assert _stdout_summary(capsys) == {
        "metrics_write_failed": False,
        "total_suppressed": 2,
        "cluster_count": 1,
    }


def test_metrics_write_failure_surfaces_on_stdout(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    """OSError on metrics-write → exit 0, but stdout signals metrics_write_failed=true.

    The grading stage's pattern: emit counters via stdout so the orchestrator's
    `outputs:` block (and downstream alerting) can detect infrastructure
    failures even when the artifact never reaches disk.
    """
    filtered_path = tmp_path / "conflict" / "filtered_findings.json"
    _write_payload(
        filtered_path,
        [_filtered_finding(skill_id="skill/b", conflict_winner_skill_id="skill/a")],
    )

    # A regular file cannot also be a directory; using it as the parent of
    # metrics_out forces `parent.mkdir(...)` to raise OSError.
    blocking_file = tmp_path / "blocked"
    blocking_file.write_text("", encoding="utf-8")
    metrics_out = blocking_file / "metrics.json"

    assert _run(filtered_path, metrics_out) == 0
    assert not metrics_out.exists()
    assert _stdout_summary(capsys) == {
        "metrics_write_failed": True,
        "total_suppressed": 1,
        "cluster_count": 1,
    }


# --------- CLI ---------


def test_cli_requires_all_args() -> None:
    with pytest.raises(SystemExit) as exc:
        compute_conflict_metrics.main([])
    assert exc.value.code == 2
