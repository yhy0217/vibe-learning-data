"""Tests for compute-task-diff.py — Orca-vs-local task diff."""

from __future__ import annotations

import importlib.util
import json
import subprocess
import sys
import textwrap
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "compute-task-diff.py"


def _import_diff_module():
    spec = importlib.util.spec_from_file_location("compute_task_diff_mod", SCRIPT)
    mod = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(mod)
    return mod


def _local_task(
    *,
    title: str = "T",
    description: str = "",
    depends_on: list[str] | None = None,
    repo: str = "git@github.com:Faire/backend.git",
    phase_id=1,
    group_id: str = "DB",
) -> dict:
    return {
        "title": title,
        "description": description,
        "depends_on": depends_on or [],
        "repo": repo,
        "phase_id": phase_id,
        "group_id": group_id,
    }


def _orca_task(
    **fields,
) -> dict:
    base = {
        "title": "T",
        "description": "",
        "depends_on": [],
        "repo": "git@github.com:Faire/backend.git",
        "phase_id": 1,
        "group_id": "DB",
        "status": "pending",
    }
    base.update(fields)
    return base


# ---------------------------------------------------------------------------
# Library tests (compute_diff)
# ---------------------------------------------------------------------------


def test_compute_diff_empty_when_both_sides_match():
    mod = _import_diff_module()
    common = {
        "P1.DB.1": (_orca_task(), _local_task()),
        "P1.BE.1": (_orca_task(group_id="BE"), _local_task(group_id="BE")),
    }
    orca = {tid: orca_t for tid, (orca_t, _) in common.items()}
    local = {tid: local_t for tid, (_, local_t) in common.items()}
    diff = mod.compute_diff(orca, local)
    assert diff["is_empty"] is True
    assert diff["orca_only"] == []
    assert diff["local_only"] == []
    assert diff["modified"] == []
    assert diff["matching"] == ["P1.BE.1", "P1.DB.1"]


def test_compute_diff_orca_only_emits_summary_entry():
    mod = _import_diff_module()
    orca = {"P2.NEW.1": _orca_task(title="New thing", status="pending", group_id="BE")}
    local = {}
    diff = mod.compute_diff(orca, local)
    assert diff["is_empty"] is False
    assert diff["orca_only"] == [
        {"task_id": "P2.NEW.1", "title": "New thing", "status": "pending"}
    ]
    assert diff["local_only"] == []
    assert diff["modified"] == []


def test_compute_diff_local_only_emits_id_only():
    mod = _import_diff_module()
    orca = {}
    local = {"P1.OLD.5": _local_task(title="Removed in Orca")}
    diff = mod.compute_diff(orca, local)
    assert diff["local_only"] == [{"task_id": "P1.OLD.5"}]
    assert diff["is_empty"] is False


def test_compute_diff_modified_lists_per_field_changes():
    mod = _import_diff_module()
    orca = {
        "P1.BE.1": _orca_task(
            title="new title", depends_on=["P1.DB.1", "P1.DB.2"], group_id="BE"
        )
    }
    local = {
        "P1.BE.1": _local_task(title="old title", depends_on=["P1.DB.1"], group_id="BE")
    }
    diff = mod.compute_diff(orca, local)
    assert diff["matching"] == []
    assert len(diff["modified"]) == 1
    entry = diff["modified"][0]
    assert entry["task_id"] == "P1.BE.1"
    assert entry["field_diffs"]["title"] == {"local": "old title", "orca": "new title"}
    assert entry["field_diffs"]["depends_on"] == {
        "local": ["P1.DB.1"],
        "orca": ["P1.DB.1", "P1.DB.2"],
    }


def test_compute_diff_depends_on_order_does_not_trigger_diff():
    mod = _import_diff_module()
    orca = {"P1.BE.1": _orca_task(depends_on=["P1.DB.2", "P1.DB.1"])}
    local = {"P1.BE.1": _local_task(depends_on=["P1.DB.1", "P1.DB.2"])}
    diff = mod.compute_diff(orca, local)
    assert diff["modified"] == []
    assert diff["matching"] == ["P1.BE.1"]


def test_compute_diff_phase_group_int_vs_string_matches():
    mod = _import_diff_module()
    orca = {"P1.DB.1": _orca_task(phase_id=1, group_id="DB")}
    local = {"P1.DB.1": _local_task(phase_id="1", group_id="DB")}
    diff = mod.compute_diff(orca, local)
    assert diff["modified"] == []
    assert diff["matching"] == ["P1.DB.1"]


def test_compute_diff_status_difference_does_not_trigger_diff():
    """status is a runtime concern, not a diffable field."""
    mod = _import_diff_module()
    orca = {"P1.DB.1": _orca_task(status="completed")}
    local = {"P1.DB.1": _local_task()}
    diff = mod.compute_diff(orca, local)
    assert diff["modified"] == []
    assert diff["is_empty"] is True


def test_compute_diff_mixed_categories():
    mod = _import_diff_module()
    orca = {
        "A": _orca_task(title="A"),
        "B": _orca_task(title="B-new"),
        "D": _orca_task(title="new-D", status="pending"),
    }
    local = {
        "A": _local_task(title="A"),
        "B": _local_task(title="B-old"),
        "C": _local_task(title="local-only-C"),
    }
    diff = mod.compute_diff(orca, local)
    assert diff["matching"] == ["A"]
    assert [e["task_id"] for e in diff["modified"]] == ["B"]
    assert diff["orca_only"] == [
        {"task_id": "D", "title": "new-D", "status": "pending"}
    ]
    assert diff["local_only"] == [{"task_id": "C"}]
    assert diff["is_empty"] is False


# ---------------------------------------------------------------------------
# CLI integration tests (real parse-tasks.py + tasks.md fixture)
# ---------------------------------------------------------------------------


def _write_minimal_spec(
    tmp_path: Path,
    name: str,
    tasks_md_body: str,
) -> Path:
    spec_dir = tmp_path / "specs" / name
    spec_dir.mkdir(parents=True)
    (spec_dir / "spec.json").write_text(
        json.dumps({"id": name, "spec": {"name": name}, "version": "1.0"})
    )
    (spec_dir / "tasks.md").write_text(tasks_md_body)
    return spec_dir


_TASKS_MD_FIXTURE = textwrap.dedent(
    """\
    ---
    spec_id: 20260601-test
    last_modified_at: 2026-06-01T00:00:00Z
    ---

    # Tasks

    ## Phase 1: Setup

    ### Group: DB — Database

    #### Task P1.DB.1: Create schema

    | Field           | Value                            |
    | --------------- | ---------------------------------- |
    | Priority        | P1                                 |
    | Repo            | `git@github.com:Faire/backend.git` |
    | Depends on      | _(none)_                            |

    **Code pointers:**

    - _(none)_

    **Description:**

    Make a table.

    #### Task P1.DB.2: Backfill

    | Field           | Value                            |
    | --------------- | ---------------------------------- |
    | Priority        | P1                                 |
    | Repo            | `git@github.com:Faire/backend.git` |
    | Depends on      | P1.DB.1                            |

    **Code pointers:**

    - _(none)_

    **Description:**

    Backfill the table.
    """
)


def _run_cli(spec_dir: Path, orca_tasks_path: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [
            sys.executable,
            str(SCRIPT),
            "--spec-dir",
            str(spec_dir),
            "--orca-tasks",
            str(orca_tasks_path),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_cli_end_to_end_matching_diff(tmp_path):
    spec_dir = _write_minimal_spec(tmp_path, "20260601-test", _TASKS_MD_FIXTURE)
    orca_path = tmp_path / "orca-tasks.json"
    orca_path.write_text(
        json.dumps(
            {
                "spec": {"id": "test", "name": "Test"},
                "tasks": {
                    "P1.DB.1": {
                        "title": "Create schema",
                        "description": "Make a table.",
                        "depends_on": [],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "completed",
                    },
                    "P1.DB.2": {
                        "title": "Backfill",
                        "description": "Backfill the table.",
                        "depends_on": ["P1.DB.1"],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "pending",
                    },
                },
            }
        )
    )
    result = _run_cli(spec_dir, orca_path)
    assert result.returncode == 0, result.stderr
    diff = json.loads(result.stdout)
    assert diff["is_empty"] is True
    assert sorted(diff["matching"]) == ["P1.DB.1", "P1.DB.2"]


def test_cli_end_to_end_accepts_legacy_milestone_envelope(tmp_path):
    """Pre-migration orca-tasks.json files used a `milestone` envelope key.
    compute-task-diff.py reads only `tasks`, so the legacy shape still works."""
    spec_dir = _write_minimal_spec(tmp_path, "20260601-test", _TASKS_MD_FIXTURE)
    orca_path = tmp_path / "orca-tasks.json"
    orca_path.write_text(
        json.dumps(
            {
                "milestone": {"id": "legacy"},
                "tasks": {
                    "P1.DB.1": {
                        "title": "Create schema",
                        "description": "Make a table.",
                        "depends_on": [],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "completed",
                    },
                    "P1.DB.2": {
                        "title": "Backfill",
                        "description": "Backfill the table.",
                        "depends_on": ["P1.DB.1"],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "pending",
                    },
                },
            }
        )
    )
    result = _run_cli(spec_dir, orca_path)
    assert result.returncode == 0, result.stderr
    diff = json.loads(result.stdout)
    assert diff["is_empty"] is True


def test_cli_end_to_end_mixed_diff(tmp_path):
    """Plan scenario: tasks.md has {A, B, C}; Orca returns {A modified, B, D}."""
    fixture = textwrap.dedent(
        """\
        ---
        spec_id: 20260601-mixed
        last_modified_at: 2026-06-01T00:00:00Z
        ---

        # Tasks

        ## Phase 1: P1

        ### Group: DB — Database

        #### Task P1.DB.A: A title

        | Field           | Value                            |
        | --------------- | ---------------------------------- |
        | Priority        | P1                                 |
        | Repo            | `git@github.com:Faire/backend.git` |
        | Depends on      | _(none)_                            |

        **Code pointers:**

        - _(none)_

        **Description:**

        A.

        #### Task P1.DB.B: B title

        | Field           | Value                            |
        | --------------- | ---------------------------------- |
        | Priority        | P1                                 |
        | Repo            | `git@github.com:Faire/backend.git` |
        | Depends on      | P1.DB.A                            |

        **Code pointers:**

        - _(none)_

        **Description:**

        B.

        #### Task P1.DB.C: C title

        | Field           | Value                            |
        | --------------- | ---------------------------------- |
        | Priority        | P1                                 |
        | Repo            | `git@github.com:Faire/backend.git` |
        | Depends on      | P1.DB.A, P1.DB.B                   |

        **Code pointers:**

        - _(none)_

        **Description:**

        C.
        """
    )
    spec_dir = _write_minimal_spec(tmp_path, "20260601-mixed", fixture)

    orca_path = tmp_path / "orca-tasks.json"
    orca_path.write_text(
        json.dumps(
            {
                "spec": {"id": "mixed", "name": "Mixed"},
                "tasks": {
                    "P1.DB.A": {
                        "title": "A title",
                        "description": "A.",
                        # depends_on differs: Orca added a new dep
                        "depends_on": ["P1.DB.X"],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "completed",
                    },
                    "P1.DB.B": {
                        "title": "B title",
                        "description": "B.",
                        "depends_on": ["P1.DB.A"],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "pending",
                    },
                    # C dropped, D added
                    "P1.DB.D": {
                        "title": "D added in Orca",
                        "description": "D.",
                        "depends_on": [],
                        "repo": "git@github.com:Faire/backend.git",
                        "phase_id": 1,
                        "group_id": "DB",
                        "status": "pending",
                    },
                },
            }
        )
    )
    result = _run_cli(spec_dir, orca_path)
    assert result.returncode == 0, result.stderr
    diff = json.loads(result.stdout)
    assert diff["is_empty"] is False
    assert diff["orca_only"] == [
        {"task_id": "P1.DB.D", "title": "D added in Orca", "status": "pending"}
    ]
    assert diff["local_only"] == [{"task_id": "P1.DB.C"}]
    assert [e["task_id"] for e in diff["modified"]] == ["P1.DB.A"]
    assert diff["matching"] == ["P1.DB.B"]


def test_cli_errors_on_missing_orca_tasks_file(tmp_path):
    spec_dir = _write_minimal_spec(tmp_path, "20260601-test", _TASKS_MD_FIXTURE)
    result = _run_cli(spec_dir, tmp_path / "missing.json")
    assert result.returncode == 1
    assert "not found" in result.stderr


def test_cli_errors_on_malformed_orca_tasks_json(tmp_path):
    spec_dir = _write_minimal_spec(tmp_path, "20260601-test", _TASKS_MD_FIXTURE)
    bad = tmp_path / "bad.json"
    bad.write_text("not json")
    result = _run_cli(spec_dir, bad)
    assert result.returncode == 1
    assert "could not parse" in result.stderr
