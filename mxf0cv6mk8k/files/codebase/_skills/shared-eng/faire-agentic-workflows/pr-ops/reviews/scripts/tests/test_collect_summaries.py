"""Tests for collect_summaries.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import collect_summaries


def _write_skill_file(
    findings_dir: Path,
    filename: str,
    payload: dict[str, Any],
) -> Path:
    findings_dir.mkdir(parents=True, exist_ok=True)
    path = findings_dir / filename
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
    return path


def _run(findings_dir: Path, tmp_path: Path) -> tuple[int, Path, dict[str, Any]]:
    summaries_out = tmp_path / "summaries" / "summaries.json"
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = collect_summaries.main(
            [
                "--findings-dir",
                str(findings_dir),
                "--summaries-out",
                str(summaries_out),
            ]
        )
    summary = json.loads(buf.getvalue().strip()) if rc == 0 else {}
    return rc, summaries_out, summary


def _read_out(path: Path) -> list[dict[str, Any]]:
    return json.loads(path.read_text(encoding="utf-8"))["summaries"]


def test_collects_summary_from_skill_file(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir,
        "review-logic-correctness.json",
        {
            "skill_id": "review-logic-correctness",
            "triggered_by": ["always_review"],
            "summary": "Overall the change looks coherent.",
            "findings": [],
        },
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [
        {
            "skill_id": "review-logic-correctness",
            "summary": "Overall the change looks coherent.",
        }
    ]
    assert summary == {"summary_count": 1, "skipped_skill_files": 0}


def test_skips_empty_and_whitespace_summary(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir, "a.json", {"skill_id": "a", "summary": "", "findings": []}
    )
    _write_skill_file(
        findings_dir, "b.json", {"skill_id": "b", "summary": "   \n ", "findings": []}
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == []
    assert summary == {"summary_count": 0, "skipped_skill_files": 0}


def test_skips_file_without_summary_key(tmp_path: Path) -> None:
    # codex_review.json carries findings but never a summary.
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir,
        "codex_review.json",
        {
            "skill_id": "codex_review",
            "findings": [
                {
                    "file_path": "a.py",
                    "line_range": [1, 1],
                    "description": "x",
                    "confidence": 0.5,
                    "severity": 0.5,
                }
            ],
        },
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == []
    assert summary == {"summary_count": 0, "skipped_skill_files": 0}


def test_skips_malformed_file_without_error(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    findings_dir.mkdir(parents=True)
    (findings_dir / "bad.json").write_text("{not json", encoding="utf-8")
    _write_skill_file(
        findings_dir, "good.json", {"skill_id": "good", "summary": "ok", "findings": []}
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [{"skill_id": "good", "summary": "ok"}]
    assert summary == {"summary_count": 1, "skipped_skill_files": 1}


def test_collects_multiple_skills_in_filename_order(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir,
        "alpha.json",
        {"skill_id": "alpha", "summary": "A", "findings": []},
    )
    _write_skill_file(
        findings_dir,
        "beta.json",
        {"skill_id": "beta", "summary": "B", "findings": []},
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [
        {"skill_id": "alpha", "summary": "A"},
        {"skill_id": "beta", "summary": "B"},
    ]
    assert summary == {"summary_count": 2, "skipped_skill_files": 0}


def test_summary_only_skill_without_findings_array(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir,
        "summary-skill.json",
        {"skill_id": "summary-skill", "summary": "Just an overview."},
    )

    rc, out, summary = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [
        {"skill_id": "summary-skill", "summary": "Just an overview."}
    ]
    assert summary == {"summary_count": 1, "skipped_skill_files": 0}


def test_skill_id_falls_back_to_filename_stem(tmp_path: Path) -> None:
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir, "fallback.json", {"summary": "No skill id here.", "findings": []}
    )

    rc, out, _ = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [{"skill_id": "fallback", "summary": "No skill id here."}]


def test_skill_id_keyed_off_filename_stem_not_payload(tmp_path: Path) -> None:
    # The orchestrator-controlled findings filename is authoritative; a stale or
    # copied payload `skill_id` must not become the summary's marker key.
    findings_dir = tmp_path / "findings"
    _write_skill_file(
        findings_dir,
        "review-logic.json",
        {"skill_id": "totally-different", "summary": "ok", "findings": []},
    )

    rc, out, _ = _run(findings_dir, tmp_path)

    assert rc == 0
    assert _read_out(out) == [{"skill_id": "review-logic", "summary": "ok"}]


def test_missing_findings_dir_is_empty_success(tmp_path: Path) -> None:
    rc, out, summary = _run(tmp_path / "does_not_exist", tmp_path)

    assert rc == 0
    assert _read_out(out) == []
    assert summary == {"summary_count": 0, "skipped_skill_files": 0}


def test_findings_dir_not_a_directory_errors(tmp_path: Path) -> None:
    not_a_dir = tmp_path / "afile"
    not_a_dir.write_text("x", encoding="utf-8")
    summaries_out = tmp_path / "summaries.json"

    rc = collect_summaries.main(
        ["--findings-dir", str(not_a_dir), "--summaries-out", str(summaries_out)]
    )

    assert rc == 1
