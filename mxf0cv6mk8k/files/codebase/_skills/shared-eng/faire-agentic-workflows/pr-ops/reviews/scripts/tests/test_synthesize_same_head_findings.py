"""Tests for synthesize_same_head_findings.py."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
import synthesize_same_head_findings as sshf


def _write_summary(path: Path, **overrides: object) -> None:
    payload = {
        "head_sha": "bbb222",
        "already_reviewed": True,
        "needs_reemission": False,
    }
    payload.update(overrides)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload), encoding="utf-8")


def test_writes_empty_findings_on_same_head_no_reemission(tmp_path: Path) -> None:
    summary = tmp_path / "pr_summary.json"
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_summary(summary)

    result = sshf.run(
        pr_summary=summary, surviving_out=surviving, filtered_out=filtered
    )

    assert result == {"findings_count": 0}
    assert json.loads(surviving.read_text()) == {"findings": []}
    assert json.loads(filtered.read_text()) == {"findings": []}


def test_rejects_when_not_already_reviewed(tmp_path: Path) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, already_reviewed=False)

    with pytest.raises(ValueError, match="already_reviewed=true"):
        sshf.run(
            pr_summary=summary,
            surviving_out=tmp_path / "s.json",
            filtered_out=tmp_path / "f.json",
        )


def test_rejects_when_needs_reemission(tmp_path: Path) -> None:
    summary = tmp_path / "pr_summary.json"
    _write_summary(summary, needs_reemission=True)

    with pytest.raises(ValueError, match="needs_reemission=false"):
        sshf.run(
            pr_summary=summary,
            surviving_out=tmp_path / "s.json",
            filtered_out=tmp_path / "f.json",
        )


def test_main_exits_nonzero_on_missing_summary(
    tmp_path: Path, capsys: pytest.CaptureFixture
) -> None:
    code = sshf.main(
        [
            "--pr-summary",
            str(tmp_path / "missing.json"),
            "--surviving-out",
            str(tmp_path / "s.json"),
            "--filtered-out",
            str(tmp_path / "f.json"),
        ]
    )
    assert code == 1


def test_main_writes_files_and_prints_summary(
    tmp_path: Path, capsys: pytest.CaptureFixture
) -> None:
    summary = tmp_path / "pr_summary.json"
    surviving = tmp_path / "conflict" / "surviving_findings.json"
    filtered = tmp_path / "conflict" / "filtered_findings.json"
    _write_summary(summary)

    code = sshf.main(
        [
            "--pr-summary",
            str(summary),
            "--surviving-out",
            str(surviving),
            "--filtered-out",
            str(filtered),
        ]
    )

    assert code == 0
    assert json.loads(capsys.readouterr().out) == {"findings_count": 0}
    assert surviving.exists()
    assert filtered.exists()
