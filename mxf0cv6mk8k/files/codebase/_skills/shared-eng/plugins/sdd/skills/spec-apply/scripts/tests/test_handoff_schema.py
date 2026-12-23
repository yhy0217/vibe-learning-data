"""
Tests for schema/handoff.json.

Validates the file-based handoff contract produced by parse-tasks.py for
.local/spec-apply/handoff.json.
"""

import json
import subprocess
import sys
from pathlib import Path

import pytest
from jsonschema import ValidationError as JSValidationError
from jsonschema import validate as jsonschema_validate

SCRIPTS_DIR = Path(__file__).resolve().parent.parent
TESTS_DIR = Path(__file__).resolve().parent
PARSE_TASKS = SCRIPTS_DIR / "parse-tasks.py"
SCHEMA_PATH = SCRIPTS_DIR.parent / "schema" / "handoff.json"
TASKS_MD_PATH = TESTS_DIR / "fixtures" / "handoff_tasks.md"

SPEC_JSON = {
    "id": "20260318-handoff-schema-test",
    "version": "1.0",
    "spec": {
        "name": "Handoff Schema Test",
        "description": "Fixture spec for validating parse-tasks handoff output",
    },
}


def load_schema() -> dict:
    """Load schema/handoff.json from its canonical location."""
    with open(SCHEMA_PATH) as f:
        return json.load(f)


@pytest.fixture()
def spec_dir(tmp_path: Path) -> Path:
    """Create a minimal spec dir that parse-tasks.py can consume end-to-end."""
    path = tmp_path / ".specs" / "20260318-handoff-schema-test"
    path.mkdir(parents=True)
    (path / "spec.json").write_text(json.dumps(SPEC_JSON))
    (path / "tasks.md").write_text(TASKS_MD_PATH.read_text())
    return path


def run_parse_tasks(spec_dir: Path) -> dict:
    """Run parse-tasks.py for a spec dir and return the parsed JSON payload."""
    result = subprocess.run(
        [sys.executable, str(PARSE_TASKS), "--spec-dir", str(spec_dir)],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 0, result.stderr
    return json.loads(result.stdout)


def make_valid_handoff() -> dict:
    """Return the canonical example handoff payload from the schema."""
    schema = load_schema()
    examples = schema.get("examples", [])
    assert examples, "schema/handoff.json must include at least one example"
    return examples[0]


def validate_handoff(handoff: dict) -> None:
    """Validate a handoff payload against schema/handoff.json."""
    jsonschema_validate(instance=handoff, schema=load_schema())


def test_parse_tasks_output_validates_against_schema(spec_dir: Path) -> None:
    """The real parse-tasks output for a valid spec dir must match the schema."""
    handoff = run_parse_tasks(spec_dir)
    task = handoff["tasks"]["P1.DB.1"]
    assert "phase_name" not in task
    assert "group_name" not in task
    validate_handoff(handoff)


@pytest.mark.parametrize(
    ("task_id", "expected_bridge_task_type"),
    [
        ("P1.DB.1", None),
        ("P2.FE.1", None),
        ("P2.WEB_API.1", "WEB_API"),
        ("P2.BF.1", "BF"),
        ("P2.RPC_CONFIG.1", "RPC_CONFIG"),
    ],
)
def test_parse_tasks_sets_bridge_task_type_from_group_id(
    spec_dir: Path,
    task_id: str,
    expected_bridge_task_type: str | None,
) -> None:
    """Reserved bridge group ids emit the documented enum value; regular tasks emit null."""
    handoff = run_parse_tasks(spec_dir)

    assert handoff["tasks"][task_id]["bridge_task_type"] == expected_bridge_task_type


def test_schema_example_validates() -> None:
    """The schema example stays in sync with the schema definition."""
    validate_handoff(make_valid_handoff())


def test_task_requires_deployment_unit() -> None:
    """deployment_unit is required and cannot be omitted."""
    handoff = make_valid_handoff()
    del handoff["tasks"]["P1.DB.1"]["deployment_unit"]

    with pytest.raises(JSValidationError):
        validate_handoff(handoff)


def test_groups_map_requires_phase_scoped_keys() -> None:
    """Legacy group keys like DB must be rejected in favor of {phase}:{group}."""
    handoff = make_valid_handoff()
    handoff["groups"] = {
        "DB": handoff["groups"]["1:DB"],
    }

    with pytest.raises(JSValidationError):
        validate_handoff(handoff)


def test_code_pointer_action_is_constrained() -> None:
    """Only documented code-pointer action tags may appear in handoff.json."""
    handoff = make_valid_handoff()
    handoff["tasks"]["P1.DB.1"]["code_pointers"][0]["action"] = "DELETE"

    with pytest.raises(JSValidationError):
        validate_handoff(handoff)
