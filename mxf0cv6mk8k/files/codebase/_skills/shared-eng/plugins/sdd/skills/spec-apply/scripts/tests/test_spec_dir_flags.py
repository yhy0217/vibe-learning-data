"""
Tests for --spec-dir flag across spec-apply scripts.

Covers:
  Backward compatibility: scripts work identically without the new flags
  Valid --spec-dir: script reads artifacts from the given directory
  HELP — --spec-dir appears in each script's --help output

Run:
    python3 -m pytest spec-driven-development/skills/spec-apply/scripts/tests/
"""

import json
import subprocess
import sys
from pathlib import Path

import pytest

# ---------------------------------------------------------------------------
# Paths
# ---------------------------------------------------------------------------

SCRIPTS_DIR = Path(__file__).resolve().parent.parent

PARSE_TASKS = str(SCRIPTS_DIR / "parse-tasks.py")
CHECK_DAG = str(SCRIPTS_DIR / "check-dag.py")
CREATE_INITIAL = str(SCRIPTS_DIR / "create-initial-execution-state.py")
COMPUTE_READY = str(SCRIPTS_DIR / "compute-ready-tasks.py")
UPDATE_STATE = str(SCRIPTS_DIR / "update-state.py")


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

MINIMAL_TASKS_MD = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - prd.md
---

## Phase 1: Core Implementation

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task P1.DB.1: Create brand_false_oos table

| Field      | Value                              |
| ---------- | ---------------------------------- |
| Priority   | P0                                 |
| Repo       | git@github.com:Faire/backend.git   |
| Depends on | _(none)_                           |

**Code pointers:**

- `CREATE` — `catalogs/src/main/resources/db/migration/v1__foo.sqm`

**Description:**

Create the table.
"""

DUPLICATE_GROUP_IDS_TASKS_MD = """\
---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - prd.md
---

## Phase 1: Core

### Group: DB — Database

#### Task P1.DB.1: Create table

| Field      | Value                            |
| ---------- | -------------------------------- |
| Priority   | P0                               |
| Repo       | git@github.com:Faire/backend.git |
| Depends on | _(none)_                         |

**Description:**

Create the table.

## Phase 2: Cleanup

### Group: DB — Cleanup Database

#### Task P2.DB.1: Cleanup table

| Field      | Value                            |
| ---------- | -------------------------------- |
| Priority   | P1                               |
| Repo       | git@github.com:Faire/backend.git |
| Depends on | P1.DB.1                          |

**Description:**

Cleanup the table.
"""

MINIMAL_SPEC_JSON = {
    "id": "20260101-test-feature",
    "version": "1.0",
    "spec": {
        "name": "Test Feature",
        "description": "A test feature for unit testing",
    },
}

MINIMAL_EXECUTION_STATE = {
    "version": "1.0",
    "spec_id": "20260101-test-feature",
    "feature": "Test Feature",
    "jira_project": "FD",
    "jira_epic_key": "FD-999",
    "jira_epic_url": "https://fairewholesale.atlassian.net/browse/FD-999",
    "created_at": "2026-01-01T00:00:00Z",
    "last_synced_at": "2026-01-01T00:00:00Z",
    "tasks": {
        "P1.DB.1": {
            "title": "Create brand_false_oos table",
            "priority": "P0",
            "status": "pending",
            "jira_key": "FD-1234",
            "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234",
            "depends_on": [],
            "repo": "backend",
            "samurai_request_token": None,
            "dispatched_at": None,
            "completed_at": None,
            "last_synced_at": "2026-01-01T00:00:00Z",
        }
    },
}


@pytest.fixture()
def spec_dir(tmp_path: Path) -> Path:
    """A valid spec directory with spec.json and tasks.md."""
    d = tmp_path / "specs" / "20260101-test-feature"
    d.mkdir(parents=True)
    (d / "spec.json").write_text(json.dumps(MINIMAL_SPEC_JSON))
    (d / "tasks.md").write_text(MINIMAL_TASKS_MD)
    return d


@pytest.fixture()
def spec_dir_duplicate_group_ids(tmp_path: Path) -> Path:
    """A valid spec dir where the same group_id appears in multiple phases."""
    d = tmp_path / "specs" / "20260101-duplicate-groups"
    d.mkdir(parents=True)
    spec_json = dict(MINIMAL_SPEC_JSON)
    spec_json["id"] = "20260101-duplicate-groups"
    (d / "spec.json").write_text(json.dumps(spec_json))
    (d / "tasks.md").write_text(DUPLICATE_GROUP_IDS_TASKS_MD)
    return d


@pytest.fixture()
def spec_dir_no_spec_json(tmp_path: Path) -> Path:
    """A directory that exists but has NO spec.json."""
    d = tmp_path / "specs" / "no-spec-json"
    d.mkdir(parents=True)
    return d


@pytest.fixture()
def state_file(spec_dir: Path) -> Path:
    """A valid execution-state.json inside the spec directory."""
    path = spec_dir / "execution-state.json"
    path.write_text(json.dumps(MINIMAL_EXECUTION_STATE, indent=2))
    return path


@pytest.fixture()
def updates_file(tmp_path: Path) -> Path:
    """A minimal updates.json for update-state.py."""
    path = tmp_path / "updates.json"
    path.write_text(json.dumps({"P1.DB.1": {"status": "in_progress"}}))
    return path


@pytest.fixture()
def assignments_file(tmp_path: Path) -> Path:
    """A minimal assignments.json for create-initial-execution-state.py."""
    path = tmp_path / "assignments.json"
    path.write_text(
        json.dumps(
            {
                "P1.DB.1": {
                    "jira_key": "FD-1234",
                    "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234",
                }
            }
        )
    )
    return path


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def run(args: list[str], cwd: Path | None = None) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, *args],
        capture_output=True,
        text=True,
        cwd=cwd,
    )


# ---------------------------------------------------------------------------
# Invalid --spec-dir path → exit 1, "Spec directory not found: {path}"
# ---------------------------------------------------------------------------


class TestInvalidSpecDir:
    """Non-existent --spec-dir exits 1 with the canonical error message."""

    NONEXISTENT = "/nonexistent/path/that/does/not/exist"

    def test_parse_tasks(self) -> None:
        result = run([PARSE_TASKS, "--spec-dir", self.NONEXISTENT])
        assert result.returncode == 1
        assert f"Spec directory not found: {self.NONEXISTENT}" in result.stderr

    def test_check_dag(self) -> None:
        result = run([CHECK_DAG, "--spec-dir", self.NONEXISTENT])
        assert result.returncode == 1
        assert f"Spec directory not found: {self.NONEXISTENT}" in result.stderr

    def test_create_initial_execution_state(self, assignments_file: Path) -> None:
        result = run(
            [
                CREATE_INITIAL,
                "--spec-dir",
                self.NONEXISTENT,
                "--assignments",
                str(assignments_file),
            ]
        )
        assert result.returncode == 1
        assert f"Spec directory not found: {self.NONEXISTENT}" in result.stderr

    def test_compute_ready_tasks(self) -> None:
        result = run([COMPUTE_READY, "--spec-dir", self.NONEXISTENT])
        assert result.returncode == 1
        assert f"Spec directory not found: {self.NONEXISTENT}" in result.stderr

    def test_update_state(self, updates_file: Path) -> None:
        result = run(
            [
                UPDATE_STATE,
                "--spec-dir",
                self.NONEXISTENT,
                "--updates",
                str(updates_file),
            ]
        )
        assert result.returncode == 1
        assert f"Spec directory not found: {self.NONEXISTENT}" in result.stderr


# ---------------------------------------------------------------------------
# Existing directory without spec.json → exit 1, "No spec.json found in: {path}"
# ---------------------------------------------------------------------------


class TestNoSpecJson:
    """Existing directory without spec.json exits 1 with the canonical error message."""

    def test_parse_tasks(self, spec_dir_no_spec_json: Path) -> None:
        result = run([PARSE_TASKS, "--spec-dir", str(spec_dir_no_spec_json)])
        assert result.returncode == 1
        assert f"No spec.json found in: {spec_dir_no_spec_json}" in result.stderr

    def test_check_dag(self, spec_dir_no_spec_json: Path) -> None:
        result = run([CHECK_DAG, "--spec-dir", str(spec_dir_no_spec_json)])
        assert result.returncode == 1
        assert f"No spec.json found in: {spec_dir_no_spec_json}" in result.stderr

    def test_create_initial_execution_state(
        self, spec_dir_no_spec_json: Path, assignments_file: Path
    ) -> None:
        result = run(
            [
                CREATE_INITIAL,
                "--spec-dir",
                str(spec_dir_no_spec_json),
                "--assignments",
                str(assignments_file),
            ]
        )
        assert result.returncode == 1
        assert f"No spec.json found in: {spec_dir_no_spec_json}" in result.stderr

    def test_compute_ready_tasks(self, spec_dir_no_spec_json: Path) -> None:
        result = run([COMPUTE_READY, "--spec-dir", str(spec_dir_no_spec_json)])
        assert result.returncode == 1
        assert f"No spec.json found in: {spec_dir_no_spec_json}" in result.stderr

    def test_update_state(
        self, spec_dir_no_spec_json: Path, updates_file: Path
    ) -> None:
        result = run(
            [
                UPDATE_STATE,
                "--spec-dir",
                str(spec_dir_no_spec_json),
                "--updates",
                str(updates_file),
            ]
        )
        assert result.returncode == 1
        assert f"No spec.json found in: {spec_dir_no_spec_json}" in result.stderr


# ---------------------------------------------------------------------------
# Valid --spec-dir with spec.json → script reads artifacts from that dir
# ---------------------------------------------------------------------------


class TestValidSpecDir:
    """A valid --spec-dir causes the script to resolve artifacts from that directory."""

    def test_parse_tasks_reads_tasks_md_from_spec_dir(self, spec_dir: Path) -> None:
        result = run([PARSE_TASKS, "--spec-dir", str(spec_dir)])
        assert result.returncode == 0, result.stderr
        output = json.loads(result.stdout)
        assert output["spec_id"] == "20260101-test-feature"
        assert "P1.DB.1" in output["tasks"]

    def test_parse_tasks_groups_map_uses_phase_scoped_keys(
        self, spec_dir_duplicate_group_ids: Path
    ) -> None:
        result = run([PARSE_TASKS, "--spec-dir", str(spec_dir_duplicate_group_ids)])
        assert result.returncode == 0, result.stderr
        output = json.loads(result.stdout)
        groups = output["groups"]

        assert "1:DB" in groups
        assert "2:DB" in groups
        assert groups["1:DB"]["phase_id"] == 1
        assert groups["2:DB"]["phase_id"] == 2

    def test_check_dag_reads_tasks_md_from_spec_dir(self, spec_dir: Path) -> None:
        result = run([CHECK_DAG, "--spec-dir", str(spec_dir)])
        assert result.returncode == 0, result.stderr
        assert "DAG is valid" in result.stdout

    def test_compute_ready_tasks_reads_state_from_spec_dir(
        self, spec_dir: Path, state_file: Path
    ) -> None:
        result = run([COMPUTE_READY, "--spec-dir", str(spec_dir)])
        assert result.returncode == 0, result.stderr
        output = json.loads(result.stdout)
        assert "ready" in output
        assert output["counts"]["total"] == 1

    def test_update_state_reads_state_from_spec_dir(
        self, spec_dir: Path, state_file: Path, updates_file: Path
    ) -> None:
        result = run(
            [
                UPDATE_STATE,
                "--spec-dir",
                str(spec_dir),
                "--updates",
                str(updates_file),
            ]
        )
        assert result.returncode == 0, result.stderr
        assert "Updated" in result.stdout


# ---------------------------------------------------------------------------
# Backward compatibility — positional / original flags still work
# ---------------------------------------------------------------------------


class TestBackwardCompat:
    """All scripts continue to work with their pre-existing invocation style."""

    def test_parse_tasks_positional(self, spec_dir: Path) -> None:
        result = run([PARSE_TASKS, str(spec_dir / "tasks.md")])
        assert result.returncode == 0, result.stderr
        output = json.loads(result.stdout)
        assert "P1.DB.1" in output["tasks"]

    def test_check_dag_positional(self, spec_dir: Path) -> None:
        result = run([CHECK_DAG, str(spec_dir / "tasks.md")])
        assert result.returncode == 0, result.stderr
        assert "DAG is valid" in result.stdout

    def test_compute_ready_tasks_state_file_flag(
        self, spec_dir: Path, state_file: Path
    ) -> None:
        result = run([COMPUTE_READY, "--state-file", str(state_file)])
        assert result.returncode == 0, result.stderr
        output = json.loads(result.stdout)
        assert "ready" in output

    def test_update_state_state_file_flag(
        self, spec_dir: Path, state_file: Path, updates_file: Path
    ) -> None:
        result = run(
            [
                UPDATE_STATE,
                "--state-file",
                str(state_file),
                "--updates",
                str(updates_file),
            ]
        )
        assert result.returncode == 0, result.stderr
        assert "Updated" in result.stdout

    def test_parse_tasks_no_args_exits_nonzero(self) -> None:
        result = run([PARSE_TASKS])
        assert result.returncode != 0

    def test_check_dag_no_args_exits_nonzero(self) -> None:
        result = run([CHECK_DAG])
        assert result.returncode != 0


# ---------------------------------------------------------------------------
# HELP: expected flags appear in each script's --help output
# ---------------------------------------------------------------------------


class TestHelpFlags:
    """Each script's --help output documents the expected flags."""

    @pytest.mark.parametrize(
        "script",
        [PARSE_TASKS, CHECK_DAG, CREATE_INITIAL, COMPUTE_READY, UPDATE_STATE],
        ids=[
            "parse-tasks",
            "check-dag",
            "create-initial",
            "compute-ready",
            "update-state",
        ],
    )
    def test_spec_dir_in_help(self, script: str) -> None:
        result = run([script, "--help"])
        assert result.returncode == 0
        assert "--spec-dir" in result.stdout
