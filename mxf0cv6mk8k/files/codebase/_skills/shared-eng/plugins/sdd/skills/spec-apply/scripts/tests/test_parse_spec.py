"""
Tests for parse-spec.py

Validates that the script extracts spec.json metadata into a flat object,
including the optional `execution_engine` field that downstream skills
(spec-plan-update, spec-continue) branch on.

Run: pytest plugins/sdd/skills/spec-apply/scripts/tests/test_parse_spec.py
"""

import json
import subprocess
import sys
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
PARSE_SCRIPT = str(SCRIPTS_DIR / "parse-spec.py")


def _run(spec_dir: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, PARSE_SCRIPT, str(spec_dir)],
        capture_output=True,
        text=True,
    )


def _make_spec_dir(tmp_path: Path, payload: dict) -> Path:
    spec_dir = tmp_path / "20260505-test-spec"
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(json.dumps(payload, indent=2) + "\n")
    return spec_dir


def _base_payload() -> dict:
    return {
        "version": "1.0",
        "id": "20260505-test-spec",
        "spec": {
            "name": "Test Spec",
            "description": "A test spec",
        },
    }


def test_execution_engine_absent_outputs_null(tmp_path: Path) -> None:
    spec_dir = _make_spec_dir(tmp_path, _base_payload())

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["execution_engine"] is None


def test_execution_engine_orca_is_extracted(tmp_path: Path) -> None:
    payload = _base_payload()
    payload["execution_engine"] = "orca"
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["execution_engine"] == "orca"


def test_execution_engine_samurai_is_extracted(tmp_path: Path) -> None:
    payload = _base_payload()
    payload["execution_engine"] = "samurai"
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["execution_engine"] == "samurai"


def test_execution_engine_invalid_string_normalizes_to_null(tmp_path: Path) -> None:
    payload = _base_payload()
    payload["execution_engine"] = "jenkins"
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["execution_engine"] is None


def test_execution_engine_non_string_normalizes_to_null(tmp_path: Path) -> None:
    payload = _base_payload()
    payload["execution_engine"] = 42
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["execution_engine"] is None


def test_other_fields_still_extracted(tmp_path: Path) -> None:
    payload = _base_payload()
    payload["spec"]["jira_key"] = "FD-1234"
    payload["spec"]["jira_epic_url"] = "https://faire.atlassian.net/browse/FD-1234"
    payload["spec"]["slack_channel"] = {"id": "C12345", "name": "f-test"}
    payload["execution_engine"] = "orca"
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir)

    assert result.returncode == 0, result.stderr
    output = json.loads(result.stdout)
    assert output["spec_id"] == "20260505-test-spec"
    assert output["version"] == "1.0"
    assert output["name"] == "Test Spec"
    assert output["description"] == "A test spec"
    assert output["jira_key"] == "FD-1234"
    assert output["jira_epic_url"] == "https://faire.atlassian.net/browse/FD-1234"
    assert output["slack_channel"] == {"id": "C12345", "name": "f-test"}
    assert output["execution_engine"] == "orca"
