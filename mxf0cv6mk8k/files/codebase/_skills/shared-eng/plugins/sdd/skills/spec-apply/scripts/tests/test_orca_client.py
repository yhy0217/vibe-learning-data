"""Tests for `_orca_client.py` -- the thin Orca execution-state provider.

The module is intentionally devoid of Orca domain knowledge; all status
maps, slug conventions, and plan projection live behind Orca's public
``plan show --view=sdd`` CLI interface. These tests cover the SDD-side glue:

* ``run_orca`` subprocess wrapper.
* ``fetch_orca_plan`` calls ``faire orca --agent --json plan show <id>``
  and parses the JSON response.
* ``fetch_orca_tasks`` calls ``plan show --view=sdd`` and validates the
  SDD task-map shape.
* The spec-plan-update shim re-exports the same names.
"""

from __future__ import annotations

import importlib
import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

import _orca_client
import pytest
from _orca_client import (
    fetch_orca_plan,
    fetch_orca_tasks,
    plan_id_from_spec_id,
    run_orca,
)

# ---------------------------------------------------------------------------
# Helpers: plan-show payload builders
# ---------------------------------------------------------------------------


def _task(
    *,
    slug: str,
    group_id: str,
    coding_status: str | None = "pending",
    queue_state: str = "PENDING",
    pr_url: str | None = None,
    repo: str | None = None,
    title: str = "t",
    description: str = "d",
    depends_on: list[str] | None = None,
) -> dict:
    """Build a single task entry as ``faire orca --agent --json plan show`` emits it."""
    task: dict = {
        "id": slug,
        "title": title,
        "description": description,
        "group_id": group_id,
        "queue_state": queue_state,
        "depends_on": depends_on or [],
    }
    if coding_status is not None:
        task["coding_status"] = coding_status
    if pr_url is not None:
        task["pr_url"] = pr_url
    if repo is not None:
        task["repo"] = repo
    return task


def _plan_payload(
    *,
    plan_id: str = "demo-plan",
    name: str = "Demo Plan",
    tasks: list[dict] | None = None,
    groups: list[dict] | None = None,
) -> dict:
    """Build a ``full_plan_payload`` shape (top-level id/name + tasks/groups)."""
    if groups is None:
        groups = [
            {"id": "group-1", "parent_id": None, "name": "Phase 1"},
            {"id": "group-1-db", "parent_id": "group-1", "name": "Database"},
        ]
    return {
        "id": plan_id,
        "name": name,
        "groups": groups,
        "tasks": tasks or [],
        "dependencies": [],
    }


def _write_fake_faire(
    tmp_path: Path,
    *,
    payload: str = "{}",
    exit_code: int = 0,
    view_payload: str | None = None,
    view_exit_code: int = 0,
) -> Path:
    """Write a shell script that mimics ``faire orca --agent --json plan show <id>``."""
    fake_dir = tmp_path / "bin"
    fake_dir.mkdir(exist_ok=True)
    fake = fake_dir / "faire"
    view_block = (
        "  cat <<'VIEW_PAYLOAD_EOF'\n"
        f"{view_payload}\n"
        "VIEW_PAYLOAD_EOF\n"
        f"  exit {view_exit_code}\n"
        if view_payload is not None
        else '  echo "fake faire orca: --view=sdd unsupported" 1>&2\n  exit 99\n'
    )
    fake.write_text(
        "#!/bin/sh\n"
        'if [ "$1" != "orca" ]; then\n'
        "  echo \"fake faire: expected leading arg 'orca', got '$1'\" 1>&2\n"
        "  exit 98\n"
        "fi\n"
        "shift\n"
        # Args remaining: --agent --json plan show <plan_id> [--view=sdd]
        'if [ "$#" -eq 6 ] && [ "$1" = "--agent" ] && [ "$2" = "--json" ] '
        '&& [ "$3" = "plan" ] && [ "$4" = "show" ] && [ "$6" = "--view=sdd" ]; then\n'
        f"{view_block}"
        "fi\n"
        'if [ "$#" -eq 5 ] && [ "$1" = "--agent" ] && [ "$2" = "--json" ] '
        '&& [ "$3" = "plan" ] && [ "$4" = "show" ]; then\n'
        "  cat <<'PAYLOAD_EOF'\n"
        f"{payload}\n"
        "PAYLOAD_EOF\n"
        f"  exit {exit_code}\n"
        "fi\n"
        'echo "fake faire orca: unexpected args $*" 1>&2\n'
        "exit 99\n"
    )
    fake.chmod(0o755)
    return fake_dir


# ---------------------------------------------------------------------------
# plan_id_from_spec_id
# ---------------------------------------------------------------------------


def test_plan_id_from_spec_id_strips_date_prefix():
    assert plan_id_from_spec_id("20260601-auth-cutover") == "auth-cutover"
    assert plan_id_from_spec_id("auth-cutover") == "auth-cutover"


def test_plan_id_from_spec_id_returns_input_when_only_date():
    assert plan_id_from_spec_id("20260601-") == "20260601-"


# ---------------------------------------------------------------------------
# run_orca / fetch_orca_plan
# ---------------------------------------------------------------------------


def test_run_orca_returns_127_when_binary_missing(tmp_path):
    rc, stdout, stderr = run_orca(str(tmp_path / "definitely-missing"), "--agent")
    assert rc == 127
    assert stdout == ""
    assert "faire CLI not found" in stderr


def test_run_orca_prepends_orca_argv(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(tmp_path, payload='{"ok":true}')
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    rc, stdout, _ = run_orca("faire", "--agent", "--json", "plan", "show", "demo-plan")
    assert rc == 0
    assert json.loads(stdout) == {"ok": True}


def test_fetch_orca_plan_returns_parsed_payload(tmp_path, monkeypatch):
    payload = json.dumps(
        _plan_payload(tasks=[_task(slug="p1-db-1", group_id="group-1-db")])
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    parsed = fetch_orca_plan("demo-plan")
    assert parsed["id"] == "demo-plan"
    assert parsed["tasks"][0]["id"] == "p1-db-1"


def test_fetch_orca_plan_passes_json_flag(tmp_path, monkeypatch):
    """The fake shim above asserts ``--json`` is present at position 2 -- if
    we drop the flag the shim returns rc=99 and the test fails."""
    payload = '{"id":"demo","name":"Demo","groups":[],"tasks":[],"dependencies":[]}'
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    parsed = fetch_orca_plan("demo")
    assert parsed["id"] == "demo"


def test_fetch_orca_plan_raises_runtime_error_when_faire_missing(monkeypatch):
    monkeypatch.setenv("PATH", "/nonexistent-bin-dir")
    with pytest.raises(RuntimeError) as exc:
        fetch_orca_plan("demo-plan")
    assert "faire CLI not found" in str(exc.value)


def test_fetch_orca_plan_raises_when_cli_fails(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(tmp_path, payload="plan not found", exit_code=2)
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(RuntimeError) as exc:
        fetch_orca_plan("missing-plan")
    msg = str(exc.value)
    assert "faire orca --agent --json plan show missing-plan" in msg
    assert "exit 2" in msg


def test_fetch_orca_plan_raises_on_malformed_json(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(tmp_path, payload="not json at all")
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(ValueError) as exc:
        fetch_orca_plan("demo-plan")
    assert "could not parse" in str(exc.value)


def test_fetch_orca_plan_raises_on_non_object_json(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(tmp_path, payload='["not", "an", "object"]')
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(ValueError) as exc:
        fetch_orca_plan("demo-plan")
    assert "non-object" in str(exc.value)


# ---------------------------------------------------------------------------
# fetch_orca_tasks
# ---------------------------------------------------------------------------


def test_fetch_orca_tasks_prefers_sdd_view(tmp_path, monkeypatch):
    projected_payload = {
        "spec": {"id": "demo-plan", "name": "Demo Plan"},
        "tasks": {
            "P1.DB.1": {
                "title": "Create schema",
                "description": "d",
                "depends_on": [],
                "repo": "backend",
                "deployment_unit": "",
                "code_pointers": [],
                "phase_id": 1,
                "group_id": "DB",
                "bridge_task_type": None,
                "status": "completed",
                "pr_urls": ["https://github.com/Faire/backend/pull/42"],
            }
        },
    }
    raw_payload = json.dumps(
        _plan_payload(tasks=[_task(slug="p1-db-1", group_id="group-1-db")])
    )
    fake_dir = _write_fake_faire(
        tmp_path,
        payload=raw_payload,
        view_payload=json.dumps(projected_payload),
    )
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")

    assert fetch_orca_tasks("demo-plan") == projected_payload


def test_fetch_orca_tasks_accepts_legacy_plan_metadata(tmp_path, monkeypatch):
    projected_payload = {
        "plan": {"id": "demo-plan", "name": "Demo Plan"},
        "tasks": {"P1.DB.1": {"title": "Create schema", "status": "completed"}},
    }
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="raw path should not be used",
        view_payload=json.dumps(projected_payload),
    )
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")

    assert fetch_orca_tasks("demo-plan") == projected_payload


def test_fetch_orca_tasks_raises_when_faire_fails(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="raw path should not be used",
        view_payload="boom",
        view_exit_code=2,
    )
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(RuntimeError) as exc:
        fetch_orca_tasks("demo-plan")
    assert "faire orca --agent --json plan show demo-plan --view=sdd" in str(exc.value)


def test_fetch_orca_tasks_raises_on_malformed_sdd_view(tmp_path, monkeypatch):
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="raw path should not be used",
        view_payload="not json at all",
    )
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(ValueError) as exc:
        fetch_orca_tasks("demo-plan")
    assert "could not parse" in str(exc.value)


def test_fetch_orca_tasks_raises_on_non_sdd_shape(tmp_path, monkeypatch):
    raw_payload = json.dumps(
        _plan_payload(tasks=[_task(slug="p1-db-1", group_id="group-1-db")])
    )
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="raw path should not be used",
        view_payload=raw_payload,
    )
    monkeypatch.setenv("PATH", f"{fake_dir}:{os.environ['PATH']}")
    with pytest.raises(ValueError) as exc:
        fetch_orca_tasks("demo-plan")
    assert "SDD task map shape" in str(exc.value)


# ---------------------------------------------------------------------------
# spec-plan-update shim parity
# ---------------------------------------------------------------------------


def test_spec_plan_update_shim_reexports_canonical_module():
    """The shim under spec-plan-update should expose the same impl as spec-apply."""
    shim_path = (
        Path(__file__).resolve().parents[3]
        / "spec-plan-update"
        / "scripts"
        / "_orca_client.py"
    )
    spec = importlib.util.spec_from_file_location("spu_orca_client", shim_path)
    mod = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(mod)

    # Same source code (same qualified module path), so qualnames match.
    for name in (
        "fetch_orca_plan",
        "fetch_orca_tasks",
        "plan_id_from_spec_id",
        "run_orca",
    ):
        shim_fn = getattr(mod, name)
        canonical_fn = getattr(_orca_client, name)
        assert shim_fn.__name__ == canonical_fn.__name__
        assert shim_fn.__module__.endswith("orca_client")

    # The shim mirrors the canonical module's public surface.
    assert set(mod.__all__) == {
        "fetch_orca_plan",
        "fetch_orca_tasks",
        "plan_id_from_spec_id",
        "run_orca",
    }


# ---------------------------------------------------------------------------
# Smoke test: migrated CLIs still import cleanly with the slimmed surface.
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "script_rel",
    [
        "../../../spec-plan-update/scripts/fetch-orca-tasks.py",
        "../../../spec-plan-update/scripts/partition-state.py",
        "../get-orca-retro-eligible-tasks.py",
    ],
)
def test_migrated_scripts_import_cleanly(script_rel):
    script = (Path(__file__).resolve().parent / script_rel).resolve()
    assert script.is_file(), script
    result = subprocess.run(
        [sys.executable, str(script), "--help"],
        capture_output=True,
        text=True,
        check=False,
    )
    assert result.returncode == 0, result.stderr
