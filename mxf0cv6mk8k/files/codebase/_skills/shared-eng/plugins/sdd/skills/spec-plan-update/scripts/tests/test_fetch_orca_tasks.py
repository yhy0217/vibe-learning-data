"""Tests for fetch-orca-tasks.py — thin CLI around the Orca SDD view.

The script is now a small wrapper that reads ``spec.json``, derives the
plan id, and delegates to :func:`_orca_client.fetch_orca_tasks` (which
in turn calls ``faire orca --agent --json plan show <id> --view=sdd``).
All projection / status / slug logic lives behind Orca's public CLI view;
these tests only verify the CLI wiring.
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "fetch-orca-tasks.py"


def _import_fetch_module():
    """Import fetch-orca-tasks.py as a module despite its hyphenated filename."""
    spec = importlib.util.spec_from_file_location("fetch_orca_tasks_mod", SCRIPT)
    mod = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(mod)
    return mod


# ---------------------------------------------------------------------------
# Library tests (the slim shim exposes only fetch_orca_tasks + plan_id_from_spec_id)
# ---------------------------------------------------------------------------


def test_fetch_module_exposes_minimal_surface():
    mod = _import_fetch_module()
    assert set(mod.__all__) == {"fetch_orca_tasks", "plan_id_from_spec_id"}


def test_plan_id_from_spec_id_strips_date_prefix():
    mod = _import_fetch_module()
    assert mod.plan_id_from_spec_id("20260601-auth-cutover") == "auth-cutover"
    assert mod.plan_id_from_spec_id("auth-cutover") == "auth-cutover"


# ---------------------------------------------------------------------------
# SDD task-map payload helpers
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


def _group_id(group_slug: str) -> str:
    parts = group_slug.removeprefix("group-").split("-")
    if parts and parts[0].isdigit():
        parts = parts[1:]
    return "_".join(parts).upper()


def _task(
    *,
    slug: str,
    group_id: str = "group-1-db",
    coding_status: str | None = "pending",
    queue_state: str = "PENDING",
    pr_url: str | None = None,
    repo: str | None = None,
    title: str = "t",
    description: str = "d",
    depends_on: list[str] | None = None,
) -> dict:
    task: dict = {
        "id": _sdd_id(slug),
        "title": title,
        "description": description,
        "group_id": _group_id(group_id),
        "phase_id": 1,
        "repo": repo or "",
        "deployment_unit": "",
        "code_pointers": [],
        "bridge_task_type": None,
        "status": _status(coding_status),
        "depends_on": [_sdd_id(dep) for dep in depends_on or []],
        "pr_urls": [pr_url] if pr_url else [],
    }
    return task


def _plan_payload(*, tasks: list[dict], groups: list[dict] | None = None) -> dict:
    del groups
    task_map = {}
    for task in tasks:
        task_id = task["id"]
        task_map[task_id] = {key: value for key, value in task.items() if key != "id"}
    return {"spec": {"id": "demo-plan", "name": "Demo Plan"}, "tasks": task_map}


def _simple_payload(*tasks_in_group: dict) -> dict:
    return _plan_payload(tasks=list(tasks_in_group))


# ---------------------------------------------------------------------------
# CLI tests (full subprocess + fake `faire` shim with the new `--json` flag)
# ---------------------------------------------------------------------------


def _write_fake_faire(
    tmp_path: Path,
    *,
    payload: str | None = None,
    exit_code: int = 0,
    view_payload: str | None = None,
    view_exit_code: int = 0,
) -> Path:
    """Write a fake `faire` shim that mimics ``faire orca --agent --json plan show``."""
    fake_dir = tmp_path / "bin"
    fake_dir.mkdir()
    fake = fake_dir / "faire"
    payload_text = payload if payload is not None else "{}"
    if view_payload is not None:
        view_block = (
            "  cat <<'VIEW_PAYLOAD_EOF'\n"
            f"{view_payload}\n"
            "VIEW_PAYLOAD_EOF\n"
            f"  exit {view_exit_code}\n"
        )
    else:
        view_block = (
            "  cat <<'VIEW_PAYLOAD_EOF'\n"
            f"{payload_text}\n"
            "VIEW_PAYLOAD_EOF\n"
            f"  exit {exit_code}\n"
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
        f"{payload_text}\n"
        "PAYLOAD_EOF\n"
        f"  exit {exit_code}\n"
        "fi\n"
        'echo "fake faire orca: unexpected args $*" 1>&2\n'
        "exit 99\n"
    )
    fake.chmod(0o755)
    return fake_dir


def _make_spec_dir(tmp_path: Path, name: str = "20260601-test") -> Path:
    spec_dir = tmp_path / "specs" / name
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(
        json.dumps(
            {
                "version": "1.0",
                "id": name,
                "spec": {"name": "Test", "description": "test"},
            }
        )
    )
    return spec_dir


def _run_cli(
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


def test_cli_writes_default_output_path(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(slug="p1-db-1", coding_status="pending", queue_state="PENDING"),
                _task(
                    slug="p1-be-1",
                    group_id="group-1-db",
                    coding_status="pr_merged",
                    queue_state="COMPLETED",
                    depends_on=["p1-db-1"],
                ),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr

    out_path = spec_dir / ".local" / "spec-plan-update" / "orca-tasks.json"
    assert out_path.exists()
    written = json.loads(out_path.read_text())
    assert set(written["tasks"].keys()) == {"P1.DB.1", "P1.BE.1"}
    assert written["tasks"]["P1.DB.1"]["status"] == "pending"
    assert written["tasks"]["P1.BE.1"]["status"] == "completed"
    assert written["tasks"]["P1.BE.1"]["depends_on"] == ["P1.DB.1"]
    assert written["tasks"]["P1.DB.1"]["phase_id"] == 1
    assert written["tasks"]["P1.DB.1"]["group_id"] == "DB"


def test_cli_uses_sdd_view_without_bridge(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    projected = {
        "spec": {"id": "demo-plan", "name": "Demo Plan"},
        "tasks": {
            "P1.DB.1": {
                "title": "t",
                "description": "d",
                "depends_on": [],
                "repo": "backend",
                "deployment_unit": "",
                "code_pointers": [],
                "phase_id": 1,
                "group_id": "DB",
                "bridge_task_type": None,
                "status": "completed",
                "pr_urls": [],
            }
        },
    }
    fake_dir = _write_fake_faire(tmp_path, view_payload=json.dumps(projected))
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)

    assert result.returncode == 0, result.stderr
    out_path = spec_dir / ".local" / "spec-plan-update" / "orca-tasks.json"
    assert json.loads(out_path.read_text()) == projected


def test_cli_writes_to_stdout_with_dash(tmp_path):
    payload = json.dumps(_simple_payload(_task(slug="p1-db-1")))
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli(
        "--plan-id", "demo-plan", "--output", "-", fake_faire_dir=fake_dir
    )
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert "P1.DB.1" in out["tasks"]
    assert out["spec"]["id"] == "demo-plan"


def test_cli_propagates_orca_failure(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="plan not found",
        exit_code=2,
    )
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 1
    assert "faire orca --agent --json plan show" in result.stderr


def test_cli_rejects_malformed_json(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    fake_dir = _write_fake_faire(tmp_path, payload="not json at all")
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 1
    assert "could not parse" in result.stderr


def test_cli_errors_when_faire_not_on_path(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    env = os.environ.copy()
    env["PATH"] = "/nonexistent"
    result = subprocess.run(
        [sys.executable, str(SCRIPT), "--spec-dir", str(spec_dir)],
        capture_output=True,
        text=True,
        check=False,
        env=env,
    )
    assert result.returncode == 1
    assert "faire CLI not found" in result.stderr


def test_cli_requires_spec_dir_or_plan_id(tmp_path):
    """Without `--spec-dir` we cannot derive a plan id — must error unless
    `--plan-id` is supplied with `--output -`."""
    payload = json.dumps(_simple_payload(_task(slug="p1-db-1")))
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli(fake_faire_dir=fake_dir)
    assert result.returncode == 1
    assert "--spec-dir is required" in result.stderr


def test_cli_plan_id_override_used_directly(tmp_path):
    """When `--plan-id` is provided, the spec.json `id` is irrelevant."""
    spec_dir = _make_spec_dir(tmp_path, name="20260601-renamed-spec")
    payload = json.dumps(_simple_payload(_task(slug="p1-db-1")))
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli(
        "--spec-dir",
        str(spec_dir),
        "--plan-id",
        "custom-plan-id",
        fake_faire_dir=fake_dir,
    )
    assert result.returncode == 0, result.stderr
    out_path = spec_dir / ".local" / "spec-plan-update" / "orca-tasks.json"
    written = json.loads(out_path.read_text())
    assert "P1.DB.1" in written["tasks"]
