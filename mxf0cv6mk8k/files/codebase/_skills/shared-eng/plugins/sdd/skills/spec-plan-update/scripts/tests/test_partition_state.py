"""Tests for partition-state.py, especially the ``--engine orca`` path.

The ``--engine orca`` flow shells out via the shared ``_orca_client`` to
``faire orca --agent --json plan show --view=sdd``, which resolves each
task's status to the SDD
partition vocabulary (``completed`` / ``in_progress`` / ``pending`` /
``failed``). These tests use a fake ``faire`` shim that emits a
representative SDD task-map shape.
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

from _proposal_lib import partition_by_status

SCRIPT = Path(__file__).resolve().parents[1] / "partition-state.py"


def _import_partition_module():
    """Import partition-state.py as a module despite its hyphenated filename."""
    spec = importlib.util.spec_from_file_location("partition_state_mod", SCRIPT)
    mod = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(mod)
    return mod


# ---------------------------------------------------------------------------
# Fixture builders for ``faire orca --agent --json plan show --view=sdd``.
# ---------------------------------------------------------------------------


def _sdd_id(slug: str) -> str:
    parts = slug.split("-")
    if len(parts) >= 3 and parts[0].startswith("p") and parts[-1].isdigit():
        return f"P{parts[0][1:]}.{('_'.join(parts[1:-1])).upper()}.{parts[-1]}"
    return slug


def _status(coding_status: str | None) -> str:
    if coding_status in {"pr_merged", "pr_closed", "completed"}:
        return "completed"
    if coding_status in {"pr_open", "in_progress"}:
        return "in_progress"
    if coding_status == "failed":
        return "failed"
    return "pending"


def _task(
    *,
    slug: str,
    group_id: str = "group-1-db",
    coding_status: str | None = "pending",
    queue_state: str = "PENDING",
    title: str = "t",
    description: str = "d",
) -> dict:
    return {
        "id": _sdd_id(slug),
        "title": title,
        "description": description,
        "group_id": group_id,
        "depends_on": [],
        "status": _status(coding_status),
    }


def _plan_payload(*, tasks: list[dict], groups: list[dict] | None = None) -> dict:
    del groups
    task_map = {}
    for task in tasks:
        task_id = task["id"]
        task_map[task_id] = {key: value for key, value in task.items() if key != "id"}
    return {"spec": {"id": "demo-plan", "name": "Demo Plan"}, "tasks": task_map}


# ---------------------------------------------------------------------------
# build_orca_state — projected status pass-through with `pending` fallback
# ---------------------------------------------------------------------------


def test_build_orca_state_passes_through_partition_statuses():
    mod = _import_partition_module()
    projected = {
        "spec": {"id": "p", "name": "P"},
        "tasks": {
            "P1.DB.1": {"status": "completed"},
            "P1.BE.1": {"status": "in_progress"},
            "P1.FE.1": {"status": "pending"},
            "P1.FE.2": {"status": "failed"},
        },
    }
    state = mod.build_orca_state(projected)
    assert state["tasks"]["P1.DB.1"]["status"] == "completed"
    assert state["tasks"]["P1.BE.1"]["status"] == "in_progress"
    assert state["tasks"]["P1.FE.1"]["status"] == "pending"
    assert state["tasks"]["P1.FE.2"]["status"] == "failed"


def test_build_orca_state_falls_back_to_pending_for_unknown_status():
    """If the bridge ever emits a status outside the partition vocabulary
    (schema drift), partition routes it to ``pending`` so the pipeline stays
    mutable rather than aborting."""
    mod = _import_partition_module()
    projected = {
        "tasks": {
            "P1.DB.1": {"status": "pr_merged"},  # raw display alias
            "P1.BE.1": {"status": "blocked"},  # synonym not in partition vocab
            "P1.FE.1": {"status": "stopped"},
        }
    }
    state = mod.build_orca_state(projected)
    assert state["tasks"]["P1.DB.1"]["status"] == "pending"
    assert state["tasks"]["P1.BE.1"]["status"] == "pending"
    assert state["tasks"]["P1.FE.1"]["status"] == "pending"


def test_build_orca_state_handles_missing_status_field():
    mod = _import_partition_module()
    projected = {
        "tasks": {
            "P1.DB.1": {},
            "P1.BE.1": {"status": None},
        }
    }
    state = mod.build_orca_state(projected)
    assert state["tasks"]["P1.DB.1"]["status"] == "pending"
    assert state["tasks"]["P1.BE.1"]["status"] == "pending"


def test_build_orca_state_filters_invalid_task_entries():
    mod = _import_partition_module()
    projected = {
        "tasks": {
            "P1.DB.1": {"status": "completed"},
            "": {"status": "pending"},  # empty id filtered
            "P1.BE.1": "not-a-dict",  # not a dict — coerced
        }
    }
    state = mod.build_orca_state(projected)
    assert set(state["tasks"].keys()) == {"P1.DB.1", "P1.BE.1"}
    # Non-dict task entries get treated as having no status -> pending fallback.
    assert state["tasks"]["P1.BE.1"]["status"] == "pending"


def test_build_orca_state_returns_empty_for_missing_tasks_key():
    mod = _import_partition_module()
    assert mod.build_orca_state({}) == {"tasks": {}}
    assert mod.build_orca_state({"spec": {}}) == {"tasks": {}}


def test_build_orca_state_partitions_correctly():
    """End-to-end: projected map -> synthetic state -> partition_by_status."""
    mod = _import_partition_module()
    projected = {
        "tasks": {
            "P1.DB.1": {"status": "completed"},
            "P1.BE.1": {"status": "in_progress"},
            "P1.FE.1": {"status": "pending"},
            "P1.FE.2": {"status": "failed"},
        }
    }
    state = mod.build_orca_state(projected)
    parts = partition_by_status(state)
    assert parts == {
        "frozen": ["P1.DB.1"],
        "replaceable": ["P1.BE.1", "P1.FE.2"],
        "mutable": ["P1.FE.1"],
        "other": [],
    }


# ---------------------------------------------------------------------------
# CLI tests (full subprocess + fake `faire` shim that handles the new
# `--json` and `--view=sdd` flags).
# ---------------------------------------------------------------------------


def _write_fake_faire(
    tmp_path: Path,
    *,
    exit_code: int,
    payload: str,
    view_payload: str | None = None,
    view_exit_code: int = 0,
) -> Path:
    """Write a fake `faire` shim that mimics ``faire orca --agent --json plan show``."""
    fake_dir = tmp_path / "bin"
    fake_dir.mkdir(exist_ok=True)
    fake = fake_dir / "faire"
    view_block = (
        "cat <<'VIEW_PAYLOAD_EOF'\n"
        f"{view_payload}\n"
        "VIEW_PAYLOAD_EOF\n"
        f"exit {view_exit_code}\n"
        if view_payload is not None
        else f"cat <<'VIEW_PAYLOAD_EOF'\n{payload}\nVIEW_PAYLOAD_EOF\nexit {exit_code}\n"
    )
    fake.write_text(
        "#!/bin/sh\n"
        'if [ "$1" != "orca" ]; then\n'
        "  echo \"fake faire: expected leading arg 'orca', got '$1'\" 1>&2\n"
        "  exit 98\n"
        "fi\n"
        "shift\n"
        'if [ "$#" -eq 6 ] && [ "$1" = "--agent" ] && [ "$2" = "--json" ] '
        '&& [ "$3" = "plan" ] && [ "$4" = "show" ] && [ "$6" = "--view=sdd" ]; then\n'
        f"{view_block}"
        "fi\n"
        f"cat <<'PAYLOAD_EOF'\n{payload}\nPAYLOAD_EOF\n"
        f"exit {exit_code}\n"
    )
    fake.chmod(0o755)
    return fake_dir


def _make_spec_dir(tmp_path: Path, name: str = "20260601-test") -> Path:
    """Create a spec dir with a minimal spec.json so validate_spec_dir passes."""
    spec_dir = tmp_path / "specs" / name
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(
        json.dumps({"id": name, "version": "1.0", "spec": {"name": "Test"}})
    )
    return spec_dir


def _run_partition_cli(
    *args: str,
    fake_faire_dir: Path | None = None,
) -> subprocess.CompletedProcess:
    env = os.environ.copy()
    if fake_faire_dir is not None:
        env["PATH"] = f"{fake_faire_dir}:{env.get('PATH', '')}"
    return subprocess.run(
        [sys.executable, str(SCRIPT), *args],
        capture_output=True,
        text=True,
        check=False,
        env=env,
    )


def test_cli_engine_orca_writes_snapshot_and_partition(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1", coding_status="pr_merged", queue_state="COMPLETED"
                ),
                _task(slug="p1-be-1", coding_status="pr_open", queue_state="RUNNING"),
                _task(slug="p1-fe-1", coding_status="pending", queue_state="PENDING"),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, exit_code=0, payload=payload)

    result = _run_partition_cli(
        "--spec-dir",
        str(spec_dir),
        "--engine",
        "orca",
        fake_faire_dir=fake_dir,
    )
    assert result.returncode == 0, result.stderr
    parts = json.loads(result.stdout)
    assert parts == {
        "frozen": ["P1.DB.1"],
        "replaceable": ["P1.BE.1"],
        "mutable": ["P1.FE.1"],
        "other": [],
    }

    snapshot = spec_dir / ".local" / "spec-plan-update" / "orca-state-snapshot.json"
    assert snapshot.exists()
    snap = json.loads(snapshot.read_text())
    assert snap["tasks"]["P1.DB.1"]["status"] == "completed"
    assert snap["tasks"]["P1.BE.1"]["status"] == "in_progress"


def test_cli_engine_orca_uses_sdd_view_without_bridge(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    projected = {
        "spec": {"id": "demo-plan", "name": "Demo Plan"},
        "tasks": {
            "P1.DB.1": {"status": "completed"},
            "P1.BE.1": {"status": "in_progress"},
            "P1.FE.1": {"status": "pending"},
        },
    }
    fake_dir = _write_fake_faire(
        tmp_path,
        exit_code=99,
        payload="raw path should not be used",
        view_payload=json.dumps(projected),
    )
    result = _run_partition_cli(
        "--spec-dir",
        str(spec_dir),
        "--engine",
        "orca",
        fake_faire_dir=fake_dir,
    )

    assert result.returncode == 0, result.stderr
    assert json.loads(result.stdout) == {
        "frozen": ["P1.DB.1"],
        "replaceable": ["P1.BE.1"],
        "mutable": ["P1.FE.1"],
        "other": [],
    }


def test_cli_engine_orca_uses_plan_id_from_spec_id(tmp_path):
    """`--plan-id` is derived from spec.json `id` minus the YYYYMMDD- prefix."""
    spec_dir = _make_spec_dir(tmp_path, name="20260601-my-spec")
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1", coding_status="pr_merged", queue_state="COMPLETED"
                )
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, exit_code=0, payload=payload)

    result = _run_partition_cli(
        "--spec-dir",
        str(spec_dir),
        "--engine",
        "orca",
        fake_faire_dir=fake_dir,
    )
    assert result.returncode == 0, result.stderr


def test_cli_engine_orca_plan_id_override(tmp_path):
    """Explicit `--plan-id` overrides the derived value."""
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1", coding_status="pr_merged", queue_state="COMPLETED"
                )
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, exit_code=0, payload=payload)
    result = _run_partition_cli(
        "--spec-dir",
        str(spec_dir),
        "--engine",
        "orca",
        "--plan-id",
        "custom-plan",
        fake_faire_dir=fake_dir,
    )
    assert result.returncode == 0, result.stderr


def test_cli_engine_orca_propagates_cli_failure(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    fake_dir = _write_fake_faire(tmp_path, exit_code=2, payload="boom: plan not found")
    result = _run_partition_cli(
        "--spec-dir",
        str(spec_dir),
        "--engine",
        "orca",
        fake_faire_dir=fake_dir,
    )
    assert result.returncode == 1
    assert "faire orca --agent --json plan show" in result.stderr


def test_cli_engine_orca_errors_when_faire_missing(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    env = os.environ.copy()
    env["PATH"] = "/nonexistent"
    result = subprocess.run(
        [
            sys.executable,
            str(SCRIPT),
            "--spec-dir",
            str(spec_dir),
            "--engine",
            "orca",
        ],
        capture_output=True,
        text=True,
        check=False,
        env=env,
    )
    assert result.returncode == 1
    assert "faire CLI not found" in result.stderr


def test_cli_engine_samurai_still_reads_state_file(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    state = {
        "tasks": {
            "P1.DB.1": {"status": "completed"},
            "P1.BE.1": {"status": "pending"},
        }
    }
    (spec_dir / "execution-state.json").write_text(json.dumps(state))

    result = _run_partition_cli("--spec-dir", str(spec_dir))
    assert result.returncode == 0, result.stderr
    parts = json.loads(result.stdout)
    assert parts["frozen"] == ["P1.DB.1"]
    assert parts["mutable"] == ["P1.BE.1"]
