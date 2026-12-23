"""Tests for get-orca-retro-eligible-tasks.py — Plan-API retro flow.

The script invokes ``faire orca --agent --json plan show <plan_id>`` and
asks for Orca's public ``--view=sdd`` projection. The projection resolves
each task's status to the SDD partition vocabulary (``completed`` /
``in_progress`` / ``pending`` / ``failed``), so the script's eligibility
check is a single ``status == "completed"`` comparison.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "get-orca-retro-eligible-tasks.py"


# ---------------------------------------------------------------------------
# Fixture builders for ``faire orca --agent --json plan show --view=sdd`` payloads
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
    coding_status: str | None = "pr_merged",
    queue_state: str = "COMPLETED",
    pr_url: str | None = None,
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
        "pr_urls": [pr_url] if pr_url else [],
    }


def _plan_payload(*, tasks: list[dict]) -> dict:
    task_map = {}
    for task in tasks:
        task_id = task["id"]
        task_map[task_id] = {key: value for key, value in task.items() if key != "id"}
    return {"spec": {"id": "demo-plan", "name": "Demo Plan"}, "tasks": task_map}


def _make_spec_dir(tmp_path: Path, name: str = "20260601-test") -> Path:
    spec_dir = tmp_path / "specs" / name
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(
        json.dumps({"id": name, "version": "1.0", "spec": {"name": "Test"}})
    )
    return spec_dir


def _write_fake_faire(
    tmp_path: Path,
    *,
    payload: str,
    exit_code: int = 0,
    view_payload: str | None = None,
    view_exit_code: int = 0,
) -> Path:
    """Write a fake ``faire`` shim that mimics ``faire orca --agent --json plan show``."""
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


# ---------------------------------------------------------------------------
# Happy path / partitioning
# ---------------------------------------------------------------------------


def test_buckets_eligible_already_reviewed_and_no_pr_data(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/1001",
                ),
                _task(
                    slug="p1-be-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/1002",
                ),
                _task(
                    slug="p1-fe-1",
                    coding_status="pr_merged",
                    pr_url=None,
                ),
                _task(
                    slug="p1-fe-2",
                    coding_status="pr_open",
                    queue_state="RUNNING",
                    pr_url=None,
                ),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)

    deviations_dir = spec_dir / ".local" / "spec-apply"
    deviations_dir.mkdir(parents=True)
    (deviations_dir / "deviation-records.json").write_text(
        json.dumps({"P1.BE.1": {"reviewed_at": "2026-05-01T00:00:00Z"}})
    )

    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.DB.1"]
    assert out["count"] == 1
    assert out["already_reviewed"] == ["P1.BE.1"]
    assert out["no_pr_data"] == ["P1.FE.1"]
    assert out["tasks"]["P1.DB.1"]["pr_urls"] == [
        "https://github.com/Faire/backend/pull/1001"
    ]
    assert out["tasks"]["P1.BE.1"]["pr_urls"] == [
        "https://github.com/Faire/backend/pull/1002"
    ]


def test_uses_sdd_view_without_bridge(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    projected = {
        "spec": {"id": "demo-plan", "name": "Demo Plan"},
        "tasks": {
            "P1.DB.1": {
                "status": "completed",
                "pr_urls": ["https://github.com/Faire/backend/pull/1001"],
            }
        },
    }
    fake_dir = _write_fake_faire(
        tmp_path,
        payload="raw path should not be used",
        exit_code=99,
        view_payload=json.dumps(projected),
    )

    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)

    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.DB.1"]
    assert out["tasks"]["P1.DB.1"]["pr_urls"] == [
        "https://github.com/Faire/backend/pull/1001"
    ]


def test_skips_non_completed_tasks(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(slug="p1-db-1", coding_status="pending", queue_state="PENDING"),
                _task(slug="p1-be-1", coding_status="pr_open", queue_state="RUNNING"),
                _task(slug="p1-fe-1", coding_status="failed", queue_state="FAILED"),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == []
    assert out["already_reviewed"] == []
    assert out["no_pr_data"] == []
    assert out["tasks"] == {}


def test_pr_closed_treated_as_completed(tmp_path):
    """Orca resolves coding_status `pr_closed` to partition `completed`,
    so the retro script picks it up automatically."""
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1",
                    coding_status="pr_closed",
                    pr_url="https://github.com/Faire/backend/pull/9",
                )
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.DB.1"]


def test_missing_deviation_cache_returns_all_eligible(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/1",
                ),
                _task(
                    slug="p1-be-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/2",
                ),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.BE.1", "P1.DB.1"]
    assert out["already_reviewed"] == []


def test_sorted_output_for_stable_diffs(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p2-fe-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/3",
                ),
                _task(
                    slug="p1-db-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/1",
                ),
                _task(
                    slug="p1-be-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/2",
                ),
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.BE.1", "P1.DB.1", "P2.FE.1"]


def test_reverse_slugifies_task_ids_to_sdd_format(tmp_path):
    """Eligible list keys must match local tasks.md (SDD `P{n}.{GROUP}.{m}`)."""
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p2-frontend-ui-3",
                    group_id="group-2-frontend-ui",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/77",
                )
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P2.FRONTEND_UI.3"]


# ---------------------------------------------------------------------------
# Error paths
# ---------------------------------------------------------------------------


def test_errors_when_spec_dir_missing(tmp_path):
    result = _run_cli()
    assert result.returncode == 1
    assert "--spec-dir is required" in result.stderr


def test_errors_when_faire_not_on_path(tmp_path):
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
    assert "non-blocking" in result.stderr


def test_errors_when_faire_returns_failure(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    fake_dir = _write_fake_faire(
        tmp_path, exit_code=2, payload="plan not found on remote"
    )
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 1
    assert "faire orca --agent --json plan show" in result.stderr


def test_errors_on_malformed_payload(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    fake_dir = _write_fake_faire(tmp_path, exit_code=0, payload="not json at all")
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 1
    assert "could not parse" in result.stderr


def test_plan_id_override(tmp_path):
    """Explicit --plan-id bypasses spec.json derivation."""
    spec_dir = _make_spec_dir(tmp_path, name="20260601-renamed-spec")
    payload = json.dumps(
        _plan_payload(
            tasks=[
                _task(
                    slug="p1-db-1",
                    coding_status="pr_merged",
                    pr_url="https://github.com/Faire/backend/pull/1",
                )
            ]
        )
    )
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli(
        "--spec-dir", str(spec_dir), "--plan-id", "custom-plan", fake_faire_dir=fake_dir
    )
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out["eligible"] == ["P1.DB.1"]


def test_empty_plan_emits_empty_buckets(tmp_path):
    spec_dir = _make_spec_dir(tmp_path)
    payload = json.dumps(_plan_payload(tasks=[]))
    fake_dir = _write_fake_faire(tmp_path, payload=payload)
    result = _run_cli("--spec-dir", str(spec_dir), fake_faire_dir=fake_dir)
    assert result.returncode == 0, result.stderr
    out = json.loads(result.stdout)
    assert out == {
        "eligible": [],
        "count": 0,
        "already_reviewed": [],
        "no_pr_data": [],
        "tasks": {},
    }
