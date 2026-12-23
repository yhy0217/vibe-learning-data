"""Tests for verify.py script behavior."""

import subprocess
import sys
from pathlib import Path


def test_verify_skips_missing_file(tmp_path):
    missing = tmp_path / "missing.yaml"
    project_root = Path(__file__).resolve().parent.parent

    result = subprocess.run(
        [sys.executable, "verify.py", str(missing)],
        cwd=project_root,
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 0
    assert "Skipped (file deleted)" in result.stdout
