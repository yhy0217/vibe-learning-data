#!/usr/bin/env python3
r"""
create-initial-execution-state.py — Populate execution-state.json with task JIRA assignments

Reads the skeleton execution-state.json written by init-execution-state.py, adds
all tasks from tasks.md with their JIRA ticket keys and URLs from the assignments
file, validates the full state against state-schema.json, and writes the result.

Must be run after init-execution-state.py (Step 2) and after all JIRA story
tickets have been created (Step 3).

Usage:
    python3 create-initial-execution-state.py \\
        --spec-dir .specs/{spec_id} \\
        --assignments assignments.json

assignments.json format:
    {
      "sdd.p1.db.1": {
        "jira_key": "FD-1234",
        "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234"
      },
      "sdd.p1.be.1": {
        "jira_key": "FD-1235",
        "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1235"
      }
    }

Exit codes:
    0 — success (execution-state.json updated and schema-valid)
    1 — error (missing files, parse error, schema violation, etc.)

Dependencies:
    jsonschema  (pip install jsonschema)
"""

import argparse
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

from _parse_tasks_lib import parse_tasks_md
from _path_helpers import validate_spec_dir

try:
    from jsonschema import ValidationError as JSValidationError
    from jsonschema import validate as jsonschema_validate
except ImportError:
    print(
        "Error: jsonschema not installed. Run: pip install jsonschema", file=sys.stderr
    )
    sys.exit(1)


# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Populate execution-state.json with task JIRA assignments"
    )
    parser.add_argument(
        "--spec-dir",
        required=True,
        help="Path to the spec directory (.specs/{spec_id}/)",
    )
    parser.add_argument(
        "--assignments",
        required=True,
        help="Path to JSON file mapping task_id → {jira_key, jira_ticket_url}",
    )
    return parser.parse_args()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def load_json(path: Path) -> dict:
    try:
        with open(path, "r") as f:
            return json.load(f)
    except OSError as e:
        print(f"Error: Cannot read {path}: {e}", file=sys.stderr)
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {path}: {e}", file=sys.stderr)
        sys.exit(1)


def find_schema() -> dict | None:
    """Locate state-schema.json relative to this script (../state-schema.json)."""
    candidate = Path(__file__).resolve().parent.parent / "state-schema.json"
    if candidate.exists():
        with open(candidate) as f:
            return json.load(f)
    return None


def collect_tasks(data: dict) -> list[dict]:
    """Flat list of all tasks with the fields needed for execution-state."""
    tasks = []
    for phase in data.get("phases", []):
        for group in phase.get("groups", []):
            for task in group.get("tasks", []):
                tasks.append(
                    {
                        "id": task.get("id"),
                        "title": task.get("title", ""),
                        "priority": task.get("priority", "P1"),
                        "depends_on": task.get("depends_on", []),
                        "repo": task.get("repo", ""),
                    }
                )
    return tasks


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main() -> None:
    args = parse_args()
    spec_dir = validate_spec_dir(args.spec_dir)

    # --- Load existing skeleton state (written by init-execution-state.py) ---
    state_file = spec_dir / "execution-state.json"
    if not state_file.exists():
        print(f"❌ {state_file} not found.", file=sys.stderr)
        print(
            "   Run init-execution-state.py first to create the skeleton state.",
            file=sys.stderr,
        )
        sys.exit(1)

    state = load_json(state_file)
    if not isinstance(state, dict):
        print(f"Error: {state_file} is not a JSON object", file=sys.stderr)
        sys.exit(1)

    # --- Load tasks.md ---
    tasks_md_path = spec_dir / "tasks.md"
    if not tasks_md_path.exists():
        print(f"Error: tasks.md not found in {spec_dir}", file=sys.stderr)
        sys.exit(1)
    try:
        tasks_data = parse_tasks_md(str(tasks_md_path))
    except OSError as e:
        print(f"Error: Cannot read {tasks_md_path}: {e}", file=sys.stderr)
        sys.exit(1)

    # --- Load assignments ---
    assignments = load_json(Path(args.assignments))
    if not isinstance(assignments, dict):
        print("Error: assignments file must be a JSON object", file=sys.stderr)
        sys.exit(1)

    # --- Collect tasks ---
    tasks = collect_tasks(tasks_data)
    if not tasks:
        print("Error: No tasks found in tasks.md", file=sys.stderr)
        sys.exit(1)

    # --- Check for mismatches between tasks and assignments ---
    task_ids = {t["id"] for t in tasks if t["id"]}
    assigned_ids = set(assignments.keys())

    deferred_count = len(task_ids - assigned_ids)
    if deferred_count:
        print(
            f"ℹ️  {deferred_count} task(s) without JIRA assignment (deferred — tickets "
            "will be created when dependencies clear)",
            file=sys.stderr,
        )

    extra = assigned_ids - task_ids
    if extra:
        print(
            f"Warning: {len(extra)} assignment(s) reference unknown task IDs (ignored):",
            file=sys.stderr,
        )
        for tid in sorted(extra):
            print(f"  {tid}", file=sys.stderr)

    # --- Populate tasks into the skeleton state ---
    state_tasks = {}
    for task in tasks:
        tid = task["id"]
        if tid is None:
            continue
        a = assignments.get(tid, {})
        state_tasks[tid] = {
            "title": task["title"],
            "priority": task["priority"],
            "status": "pending",
            "jira_key": a.get("jira_key", None),
            "jira_ticket_url": a.get("jira_ticket_url", None),
            "depends_on": task["depends_on"],
            "repo": task["repo"],
            "samurai_request_token": None,
            "dispatched_at": None,
            "completed_at": None,
            "last_synced_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        }

    state["tasks"] = state_tasks

    # --- Validate full state against state-schema.json ---
    schema = find_schema()
    if schema is None:
        print(
            "Warning: state-schema.json not found — skipping schema validation",
            file=sys.stderr,
        )
    else:
        try:
            jsonschema_validate(instance=state, schema=schema)
        except JSValidationError as e:
            path_str = " > ".join(str(p) for p in e.absolute_path)
            print(f"❌ Schema validation failed: {e.message}", file=sys.stderr)
            if path_str:
                print(f"   Path: {path_str}", file=sys.stderr)
            sys.exit(1)
        except Exception as e:
            print(f"❌ Schema validation error: {e}", file=sys.stderr)
            sys.exit(1)

    # --- Write updated state ---
    try:
        with open(state_file, "w") as f:
            json.dump(state, f, indent=2, ensure_ascii=False)
            f.write("\n")
    except OSError as e:
        print(f"Error: Cannot write {state_file}: {e}", file=sys.stderr)
        sys.exit(1)

    ticket_count = sum(1 for t in state_tasks.values() if t["jira_key"] is not None)
    print(f"✅ Updated {state_file}")
    print(f"   {len(state_tasks)} tasks  ·  {ticket_count} JIRA tickets assigned")


if __name__ == "__main__":
    main()
