"""Tests for assemble_acceptance_verdicts.py."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import assemble_acceptance_verdicts


def _write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def test_assemble_falls_back_to_original_finding_id_for_pr_comment(
    tmp_path: Path,
) -> None:
    pr_finding_id = "997293fe-ede8-458e-824c-0d241cf7ef00"
    non_actionable_finding_id = "11111111-1111-4111-8111-111111111111"
    concern_map = tmp_path / "concern_map.json"
    _write_json(
        concern_map,
        {
            "concerns": [
                {
                    "concern_id": "concern-0",
                    "representative_idx": 0,
                    "member_count": 1,
                    "member_comment_ids": [101],
                    "representative": {
                        "id": 101,
                        "source": "faire-review[bot]",
                        "author": "faire-review[bot]",
                        "subject_type": "line",
                        "path": "src/a.py",
                        "original_finding_id": pr_finding_id,
                    },
                },
                {
                    "concern_id": "concern-1",
                    "representative_idx": 1,
                    "member_count": 1,
                    "member_comment_ids": [102],
                    "representative": {
                        "id": 102,
                        "source": "faire-review[bot]",
                        "author": "faire-review[bot]",
                        "subject_type": "line",
                        "path": "src/b.py",
                        "original_finding_id": non_actionable_finding_id,
                    },
                },
                {
                    "concern_id": "concern-2",
                    "representative_idx": 2,
                    "member_count": 1,
                    "member_comment_ids": [103],
                    "representative": {
                        "id": 103,
                        "source": "human",
                        "author": "reviewer",
                        "subject_type": "line",
                        "path": "src/c.py",
                        "original_finding_id": None,
                    },
                },
            ]
        },
    )

    primary_dir = tmp_path / "acceptance"
    _write_json(
        primary_dir / "0.json",
        {
            "actionable": True,
            "addressed_level": "full",
            "confidence": 0.95,
            "reasoning": "Fixed in merged diff.",
        },
    )
    _write_json(
        primary_dir / "1.json",
        {
            "actionable": False,
            "confidence": 0.8,
            "reasoning": "Informational note.",
        },
    )
    _write_json(
        primary_dir / "2.json",
        {
            "actionable": True,
            "addressed_level": "none",
            "confidence": 0.9,
            "reasoning": "Not addressed.",
        },
    )

    result = assemble_acceptance_verdicts.assemble(
        concern_map_path=concern_map,
        primary_dir=primary_dir,
        regraded_dir=tmp_path / "acceptance_regraded",
    )
    by_idx = {v["idx"]: v for v in result["verdicts"]}

    assert by_idx[0]["comment_id"] == 101
    assert by_idx[0]["finding_id"] == pr_finding_id
    assert by_idx[1]["comment_id"] == 102
    assert by_idx[1]["finding_id"] == non_actionable_finding_id
    assert by_idx[2]["comment_id"] == 103
    assert by_idx[2]["finding_id"] is None
