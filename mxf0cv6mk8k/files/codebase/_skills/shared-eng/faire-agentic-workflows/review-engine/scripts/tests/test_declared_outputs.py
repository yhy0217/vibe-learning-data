from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest
from declared_outputs import declared_outputs

SCRIPT = Path(__file__).resolve().parents[1] / "declared_outputs.py"


def test_lists_each_operations_declared_outputs(tmp_path: Path) -> None:
    profile = tmp_path / "profile.yaml"
    profile.write_text(
        "operations:\n"
        "  approve_pr:\n"
        "    script: approve_pr.py\n"
        "    outputs:\n"
        "      approved: {type: boolean}\n"
        "      skipped: {type: boolean}\n"
        "  checkout_pr:\n"
        "    script: checkout_pr.py\n",
        encoding="utf-8",
    )
    assert declared_outputs(profile) == {
        "approve_pr": ["approved", "skipped"],
        "checkout_pr": [],
    }


def test_rejects_outputs_that_are_not_a_mapping(tmp_path: Path) -> None:
    profile = tmp_path / "profile.yaml"
    profile.write_text("operations:\n  a:\n    outputs: [x]\n", encoding="utf-8")
    with pytest.raises(ValueError, match="outputs must be a mapping"):
        declared_outputs(profile)


def test_todays_profile_declares_what_the_engine_relies_on() -> None:
    result = subprocess.run(
        [sys.executable, str(SCRIPT)],
        capture_output=True,
        text=True,
        check=True,
    )
    declared = json.loads(result.stdout)
    assert "already_reviewed" in declared["fetch_pr_metadata"]
    assert "title" not in declared["fetch_pr_metadata"]
    assert "skipped" in declared["approve_pr"]
    assert declared["checkout_pr"] == []
