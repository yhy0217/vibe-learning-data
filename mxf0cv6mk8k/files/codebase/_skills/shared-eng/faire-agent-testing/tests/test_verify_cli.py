"""Tests for verify.py CLI."""

import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).parent.parent
VERIFY = ROOT / "verify.py"
FIXTURES = Path(__file__).parent / "fixtures"


def _run(*args):
    return subprocess.run(
        [sys.executable, str(VERIFY), *args],
        capture_output=True,
        text=True,
    )


def test_list_verifiers():
    result = _run("--list")
    assert result.returncode == 0
    assert "schema" in result.stdout
    assert "lint" in result.stdout


def test_verify_valid_agent_schema_only():
    result = _run(str(FIXTURES / "valid_agent.yaml"), "--verifiers", "schema")
    assert result.returncode == 0
    assert "All agents verified successfully" in result.stdout


def test_verify_invalid_agent_fails():
    result = _run(str(FIXTURES / "invalid_agent.yaml"), "--verifiers", "schema")
    assert result.returncode != 0
    assert "Some agents failed verification" in result.stdout
