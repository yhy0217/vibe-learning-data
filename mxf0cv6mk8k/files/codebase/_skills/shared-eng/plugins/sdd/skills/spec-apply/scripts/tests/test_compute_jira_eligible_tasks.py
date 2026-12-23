"""
Tests for compute-jira-eligible-tasks.py

Covers both init mode (--task-map) and resume mode (--state-file), verifying
that only tasks with 0 or 1 unsatisfied dependencies are marked eligible,
and that --all overrides this to treat every candidate as eligible.
"""

import json
import subprocess
import sys
from pathlib import Path

SCRIPT = str(Path(__file__).resolve().parent.parent / "compute-jira-eligible-tasks.py")


def run_script(*args: str, input_data: dict | None = None) -> dict:
    """Run the script with given args, return parsed JSON output."""
    cmd = [sys.executable, SCRIPT, *args]
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError(f"Script failed (exit {result.returncode}): {result.stderr}")
    return json.loads(result.stdout)


def write_json(tmp_path: Path, name: str, data: dict) -> Path:
    p = tmp_path / name
    p.write_text(json.dumps(data))
    return p


# ---------------------------------------------------------------------------
# Init mode (--task-map)
# ---------------------------------------------------------------------------


class TestInitMode:
    def test_no_deps_is_eligible(self, tmp_path):
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        assert result["counts"]["eligible"] == 1
        assert result["counts"]["deferred"] == 0
        assert result["eligible"][0]["id"] == "P1.DB.1"
        assert result["eligible"][0]["unsatisfied_deps"] == 0

    def test_one_dep_is_eligible(self, tmp_path):
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.BE.1": {
                    "title": "Backend logic",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        assert result["counts"]["eligible"] == 2
        assert result["counts"]["deferred"] == 0
        ids = {e["id"] for e in result["eligible"]}
        assert ids == {"P1.DB.1", "P1.BE.1"}

    def test_two_deps_is_deferred(self, tmp_path):
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.BE.1": {
                    "title": "Feature flag",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.FE.1": {
                    "title": "Build UI",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1", "P1.BE.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        assert result["counts"]["eligible"] == 2
        assert result["counts"]["deferred"] == 1
        deferred_ids = {d["id"] for d in result["deferred"]}
        assert deferred_ids == {"P1.FE.1"}
        assert result["deferred"][0]["unsatisfied_deps"] == 2

    def test_priority_sorting(self, tmp_path):
        task_map = {
            "tasks": {
                "P1.A.1": {"title": "A", "priority": "P2", "depends_on": []},
                "P1.B.1": {"title": "B", "priority": "P0", "depends_on": []},
                "P1.C.1": {"title": "C", "priority": "P1", "depends_on": []},
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        priorities = [e["priority"] for e in result["eligible"]]
        assert priorities == ["P0", "P1", "P2"]

    def test_all_deferred(self, tmp_path):
        task_map = {
            "tasks": {
                "P1.FE.1": {
                    "title": "Build UI",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1", "P1.BE.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        assert result["counts"]["eligible"] == 0
        assert result["counts"]["deferred"] == 1

    def test_empty_tasks(self, tmp_path):
        task_map = {"tasks": {}}
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f))
        assert result["counts"]["eligible"] == 0
        assert result["counts"]["deferred"] == 0

    def test_all_flag_makes_everything_eligible(self, tmp_path):
        """With --all, tasks with 2+ deps become eligible instead of deferred."""
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.BE.1": {
                    "title": "Feature flag",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.FE.1": {
                    "title": "Build UI",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1", "P1.BE.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f), "--all")
        assert result["counts"]["eligible"] == 3
        assert result["counts"]["deferred"] == 0
        ids = {e["id"] for e in result["eligible"]}
        assert ids == {"P1.DB.1", "P1.BE.1", "P1.FE.1"}

    def test_all_flag_preserves_unsatisfied_count(self, tmp_path):
        """Even with --all, unsatisfied_deps is still correctly reported."""
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.BE.1": {
                    "title": "Feature flag",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.FE.1": {
                    "title": "Build UI",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1", "P1.BE.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f), "--all")
        fe_task = next(e for e in result["eligible"] if e["id"] == "P1.FE.1")
        assert fe_task["unsatisfied_deps"] == 2

    def test_all_flag_with_no_deferred(self, tmp_path):
        """--all is a no-op when all tasks already have 0-1 deps."""
        task_map = {
            "tasks": {
                "P1.DB.1": {
                    "title": "Create table",
                    "priority": "P0",
                    "depends_on": [],
                },
                "P1.BE.1": {
                    "title": "Backend logic",
                    "priority": "P1",
                    "depends_on": ["P1.DB.1"],
                },
            }
        }
        f = write_json(tmp_path, "tm.json", task_map)
        result = run_script("--task-map", str(f), "--all")
        assert result["counts"]["eligible"] == 2
        assert result["counts"]["deferred"] == 0


# ---------------------------------------------------------------------------
# Resume mode (--state-file)
# ---------------------------------------------------------------------------


def make_state_task(
    status="pending",
    depends_on=None,
    jira_key=None,
    priority="P1",
    title="Task",
):
    return {
        "title": title,
        "priority": priority,
        "status": status,
        "jira_key": jira_key,
        "jira_ticket_url": (
            f"https://fairewholesale.atlassian.net/browse/{jira_key}"
            if jira_key
            else None
        ),
        "depends_on": depends_on or [],
        "repo": "git@github.com:Faire/backend.git",
        "samurai_request_token": None,
        "dispatched_at": None,
        "completed_at": None,
        "last_synced_at": "2026-03-02T00:00:00Z",
    }


def make_state(tasks_dict):
    return {
        "version": "1.0",
        "spec_id": "test",
        "feature": "Test",
        "jira_project": "FD",
        "jira_epic_key": "FD-100",
        "jira_epic_url": "https://fairewholesale.atlassian.net/browse/FD-100",
        "created_at": "2026-03-02T00:00:00Z",
        "last_synced_at": "2026-03-02T00:00:00Z",
        "tasks": tasks_dict,
    }


class TestResumeMode:
    def test_completed_dep_unlocks_task(self, tmp_path):
        """Task with 2 deps where 1 is completed -> 1 unsatisfied -> eligible."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(status="completed", jira_key="FD-1"),
                "P1.BE.1": make_state_task(status="in_progress", jira_key="FD-2"),
                "P1.FE.1": make_state_task(
                    depends_on=["P1.DB.1", "P1.BE.1"],
                ),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["eligible"] == 1
        eligible_ids = {e["id"] for e in result["eligible"]}
        assert eligible_ids == {"P1.FE.1"}
        assert result["eligible"][0]["unsatisfied_deps"] == 1

    def test_task_with_jira_key_excluded(self, tmp_path):
        """Pending task that already has a jira_key should not appear as eligible."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(jira_key="FD-1", depends_on=[]),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["eligible"] == 0
        assert result["counts"]["deferred"] == 0

    def test_non_pending_tasks_excluded(self, tmp_path):
        """Completed and in-progress tasks should not appear in either list."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(status="completed", jira_key="FD-1"),
                "P1.BE.1": make_state_task(status="in_progress", jira_key="FD-2"),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["eligible"] == 0
        assert result["counts"]["deferred"] == 0

    def test_two_unsatisfied_deps_deferred(self, tmp_path):
        """Pending task with 2 unsatisfied deps remains deferred."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(
                    status="pending", jira_key="FD-1", depends_on=[]
                ),
                "P1.BE.1": make_state_task(
                    status="pending", jira_key="FD-2", depends_on=[]
                ),
                "P1.FE.1": make_state_task(
                    depends_on=["P1.DB.1", "P1.BE.1"],
                ),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["deferred"] == 1
        assert result["deferred"][0]["id"] == "P1.FE.1"
        assert result["deferred"][0]["unsatisfied_deps"] == 2

    def test_all_deps_completed_makes_eligible(self, tmp_path):
        """Pending task with all deps completed and no jira_key -> eligible."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(status="completed", jira_key="FD-1"),
                "P1.BE.1": make_state_task(status="completed", jira_key="FD-2"),
                "P1.FE.1": make_state_task(
                    depends_on=["P1.DB.1", "P1.BE.1"],
                ),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["eligible"] == 1
        assert result["eligible"][0]["id"] == "P1.FE.1"
        assert result["eligible"][0]["unsatisfied_deps"] == 0

    def test_three_deps_one_completed_still_deferred(self, tmp_path):
        """Task with 3 deps, 1 completed -> 2 unsatisfied -> deferred."""
        state = make_state(
            {
                "P1.A.1": make_state_task(status="completed", jira_key="FD-1"),
                "P1.A.2": make_state_task(
                    status="pending", jira_key="FD-2", depends_on=[]
                ),
                "P1.A.3": make_state_task(
                    status="pending", jira_key="FD-3", depends_on=[]
                ),
                "P1.B.1": make_state_task(
                    depends_on=["P1.A.1", "P1.A.2", "P1.A.3"],
                ),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f))
        assert result["counts"]["deferred"] == 1
        assert result["deferred"][0]["unsatisfied_deps"] == 2

    def test_all_flag_in_resume_mode(self, tmp_path):
        """With --all, pending tasks without jira_key become eligible regardless of dep count."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(
                    status="pending", jira_key="FD-1", depends_on=[]
                ),
                "P1.BE.1": make_state_task(
                    status="pending", jira_key="FD-2", depends_on=[]
                ),
                "P1.FE.1": make_state_task(
                    depends_on=["P1.DB.1", "P1.BE.1"],
                ),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f), "--all")
        assert result["counts"]["eligible"] == 1
        assert result["counts"]["deferred"] == 0
        assert result["eligible"][0]["id"] == "P1.FE.1"
        assert result["eligible"][0]["unsatisfied_deps"] == 2

    def test_all_flag_still_excludes_tasks_with_jira_key(self, tmp_path):
        """--all does not override the jira_key exclusion — tickets already exist."""
        state = make_state(
            {
                "P1.DB.1": make_state_task(jira_key="FD-1", depends_on=[]),
            }
        )
        f = write_json(tmp_path, "state.json", state)
        result = run_script("--state-file", str(f), "--all")
        assert result["counts"]["eligible"] == 0
        assert result["counts"]["deferred"] == 0


# ---------------------------------------------------------------------------
# Error handling
# ---------------------------------------------------------------------------


class TestErrors:
    def test_missing_file_exits_nonzero(self, tmp_path):
        cmd = [
            sys.executable,
            SCRIPT,
            "--task-map",
            str(tmp_path / "nonexistent.json"),
        ]
        result = subprocess.run(cmd, capture_output=True, text=True)
        assert result.returncode == 1

    def test_no_args_exits_nonzero(self):
        cmd = [sys.executable, SCRIPT]
        result = subprocess.run(cmd, capture_output=True, text=True)
        assert result.returncode == 1

    def test_both_args_exits_nonzero(self, tmp_path):
        f1 = write_json(tmp_path, "tm.json", {"tasks": {}})
        f2 = write_json(tmp_path, "state.json", {"tasks": {}})
        cmd = [
            sys.executable,
            SCRIPT,
            "--task-map",
            str(f1),
            "--state-file",
            str(f2),
        ]
        result = subprocess.run(cmd, capture_output=True, text=True)
        assert result.returncode == 1
