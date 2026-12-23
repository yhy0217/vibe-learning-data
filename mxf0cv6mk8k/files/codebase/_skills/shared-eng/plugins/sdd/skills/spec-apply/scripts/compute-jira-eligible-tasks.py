#!/usr/bin/env python3
r"""
compute-jira-eligible-tasks.py — Determine which tasks should have JIRA tickets

By default, only tasks with 0 or 1 unsatisfied dependencies are eligible.
Tasks with 2+ unsatisfied deps are deferred until their blockers complete.
Pass --all to mark every candidate task as eligible regardless of dependency
count (eager ticket creation).

Operates in two modes:
  --task-map   Init mode: reads the parsed task-map JSON (from parse-tasks.py).
               All deps are unsatisfied since nothing is completed yet.
  --state-file Resume mode: reads execution-state.json. Completed tasks reduce
               the unsatisfied-dep count. Tasks that already have a jira_key
               are excluded (ticket already exists).

Optional:
  --all        Treat all candidate tasks as eligible (eager mode). The
               unsatisfied_deps count is still reported for visibility.

Usage:
    # Init mode (pipe parse-tasks.py output to a file first):
    python3 compute-jira-eligible-tasks.py --task-map task_map.json

    # Init mode — eager (all tasks get tickets):
    python3 compute-jira-eligible-tasks.py --task-map task_map.json --all

    # Resume mode:
    python3 compute-jira-eligible-tasks.py \
        --state-file .specs/{spec_id}/execution-state.json

    # Resume mode — eager:
    python3 compute-jira-eligible-tasks.py \
        --state-file .specs/{spec_id}/execution-state.json --all

Output (stdout):
    {
      "eligible": [
        {
          "id": "sdd.p1.db.1",
          "title": "Create table",
          "priority": "P0",
          "depends_on": [],
          "unsatisfied_deps": 0
        }
      ],
      "deferred": [
        {
          "id": "sdd.p1.fe.1",
          "title": "Build UI",
          "priority": "P1",
          "depends_on": ["sdd.p1.be.1", "sdd.p1.be.2"],
          "unsatisfied_deps": 2
        }
      ],
      "counts": {
        "eligible": 3,
        "deferred": 2
      }
    }

Exit codes:
    0 — success
    1 — error (missing file, parse error, etc.)

Dependencies:
    stdlib only
"""

import argparse
import json
import sys
from pathlib import Path

_PRIORITY_ORDER = {"P0": 0, "P1": 1, "P2": 2}


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Compute which tasks are eligible for JIRA ticket creation"
    )
    parser.add_argument(
        "--task-map",
        default=None,
        help="Path to task-map JSON file (init mode, from parse-tasks.py output)",
    )
    parser.add_argument(
        "--state-file",
        default=None,
        help="Path to execution-state.json (resume mode)",
    )
    parser.add_argument(
        "--all",
        action="store_true",
        default=False,
        help="Treat all candidate tasks as eligible (eager mode)",
    )
    return parser.parse_args()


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


def compute_eligible_from_task_map(
    task_map: dict, *, include_all: bool = False
) -> dict:
    """Init mode: no tasks are completed, so unsatisfied count = len(depends_on)."""
    tasks = task_map.get("tasks", {})
    eligible = []
    deferred = []

    for tid, task in tasks.items():
        depends_on = task.get("depends_on", [])
        unsatisfied = len(depends_on)
        entry = {
            "id": tid,
            "title": task.get("title", ""),
            "priority": task.get("priority", "P1"),
            "depends_on": depends_on,
            "unsatisfied_deps": unsatisfied,
        }
        if include_all or unsatisfied <= 1:
            eligible.append(entry)
        else:
            deferred.append(entry)

    eligible.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))
    deferred.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))

    return {
        "eligible": eligible,
        "deferred": deferred,
        "counts": {"eligible": len(eligible), "deferred": len(deferred)},
    }


def compute_eligible_from_state(state: dict, *, include_all: bool = False) -> dict:
    """Resume mode: exclude completed/in_progress/failed tasks and those with tickets."""
    tasks = state.get("tasks", {})
    completed_ids = {tid for tid, t in tasks.items() if t.get("status") == "completed"}

    eligible = []
    deferred = []

    for tid, task in tasks.items():
        status = task.get("status", "pending")
        if status != "pending":
            continue
        if task.get("jira_key") is not None:
            continue

        depends_on = task.get("depends_on", [])
        unsatisfied = sum(1 for dep in depends_on if dep not in completed_ids)
        entry = {
            "id": tid,
            "title": task.get("title", ""),
            "priority": task.get("priority", "P1"),
            "depends_on": depends_on,
            "unsatisfied_deps": unsatisfied,
        }
        if include_all or unsatisfied <= 1:
            eligible.append(entry)
        else:
            deferred.append(entry)

    eligible.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))
    deferred.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))

    return {
        "eligible": eligible,
        "deferred": deferred,
        "counts": {"eligible": len(eligible), "deferred": len(deferred)},
    }


def main() -> None:
    args = parse_args()

    if args.task_map and args.state_file:
        print("Error: Provide --task-map or --state-file, not both", file=sys.stderr)
        sys.exit(1)

    if args.task_map:
        path = Path(args.task_map)
        if not path.exists():
            print(f"Error: {path} not found.", file=sys.stderr)
            sys.exit(1)
        task_map = load_json(path)
        result = compute_eligible_from_task_map(task_map, include_all=args.all)
    elif args.state_file:
        path = Path(args.state_file)
        if not path.exists():
            print(f"Error: {path} not found.", file=sys.stderr)
            sys.exit(1)
        state = load_json(path)
        if not isinstance(state, dict) or "tasks" not in state:
            print(
                f"Error: {path} is not a valid execution-state object",
                file=sys.stderr,
            )
            sys.exit(1)
        result = compute_eligible_from_state(state, include_all=args.all)
    else:
        print("Error: Provide --task-map or --state-file", file=sys.stderr)
        sys.exit(1)

    print(json.dumps(result, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
