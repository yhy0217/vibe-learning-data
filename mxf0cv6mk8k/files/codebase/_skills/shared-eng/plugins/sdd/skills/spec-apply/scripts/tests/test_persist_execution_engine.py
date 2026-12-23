"""
Tests for persist-execution-engine.py

Validates that the script writes `execution_engine` on spec.json without
clobbering existing fields, rejects invalid engine values, and surfaces
clear errors when spec.json is missing.

Run: pytest plugins/sdd/skills/spec-apply/scripts/tests/test_persist_execution_engine.py
"""

import json
import subprocess
import sys
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
PERSIST_SCRIPT = str(SCRIPTS_DIR / "persist-execution-engine.py")


def _run(spec_dir: Path | None, engine: str | None) -> subprocess.CompletedProcess:
    cmd = [sys.executable, PERSIST_SCRIPT]
    if spec_dir is not None:
        cmd.extend(["--spec-dir", str(spec_dir)])
    if engine is not None:
        cmd.extend(["--engine", engine])
    return subprocess.run(cmd, capture_output=True, text=True)


def _make_spec_dir(tmp_path: Path, payload: dict) -> Path:
    spec_dir = tmp_path / "20260505-test-spec"
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(json.dumps(payload, indent=2) + "\n")
    return spec_dir


def test_engine_orca_is_persisted(tmp_path: Path) -> None:
    spec_dir = _make_spec_dir(tmp_path, {"id": "20260505-test-spec", "version": "1.0"})

    result = _run(spec_dir, "orca")

    assert result.returncode == 0, result.stderr
    assert "execution_engine" in result.stdout
    assert "orca" in result.stdout
    written = json.loads((spec_dir / "spec.json").read_text())
    assert written["execution_engine"] == "orca"


def test_engine_samurai_is_persisted(tmp_path: Path) -> None:
    spec_dir = _make_spec_dir(tmp_path, {"id": "20260505-test-spec", "version": "1.0"})

    result = _run(spec_dir, "samurai")

    assert result.returncode == 0, result.stderr
    written = json.loads((spec_dir / "spec.json").read_text())
    assert written["execution_engine"] == "samurai"


def test_existing_fields_are_preserved(tmp_path: Path) -> None:
    payload = {
        "id": "20260505-test-spec",
        "version": "1.0",
        "spec": {"name": "Test", "description": "desc"},
        "execution_engine": "samurai",
        "extra_field": ["a", "b"],
    }
    spec_dir = _make_spec_dir(tmp_path, payload)

    result = _run(spec_dir, "orca")

    assert result.returncode == 0, result.stderr
    written = json.loads((spec_dir / "spec.json").read_text())
    assert written["execution_engine"] == "orca"
    assert written["id"] == payload["id"]
    assert written["version"] == payload["version"]
    assert written["spec"] == payload["spec"]
    assert written["extra_field"] == payload["extra_field"]


def test_invalid_engine_value_exits_non_zero(tmp_path: Path) -> None:
    spec_dir = _make_spec_dir(tmp_path, {"id": "20260505-test-spec", "version": "1.0"})

    result = _run(spec_dir, "jenkins")

    assert result.returncode != 0
    assert "jenkins" in result.stderr or "invalid choice" in result.stderr.lower()
    written = json.loads((spec_dir / "spec.json").read_text())
    assert "execution_engine" not in written


def test_missing_spec_json_exits_one(tmp_path: Path) -> None:
    spec_dir = tmp_path / "20260505-empty-spec"
    spec_dir.mkdir(parents=True)

    result = _run(spec_dir, "orca")

    assert result.returncode == 1
    assert "spec.json" in result.stderr


def test_missing_spec_dir_exits_one(tmp_path: Path) -> None:
    result = _run(tmp_path / "does-not-exist", "orca")

    assert result.returncode == 1
    assert "Spec directory not found" in result.stderr


def test_invalid_json_exits_one(tmp_path: Path) -> None:
    spec_dir = tmp_path / "20260505-bad-json"
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text("{not valid json")

    result = _run(spec_dir, "orca")

    assert result.returncode == 1
    assert "Invalid JSON" in result.stderr


def test_spec_json_not_object_exits_one(tmp_path: Path) -> None:
    spec_dir = tmp_path / "20260505-array-json"
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text("[1, 2, 3]")

    result = _run(spec_dir, "orca")

    assert result.returncode == 1
    assert "not a JSON object" in result.stderr
