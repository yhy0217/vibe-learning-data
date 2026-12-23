#!/usr/bin/env python3
"""
get-in-progress-tasks.py — List tasks with status 'in_progress' from execution-state.json

Reads execution-state.json and emits all tasks currently in_progress as a JSON
array, ordered by priority (P0 first). The output is consumed by the skill to
drive JIRA status syncing — one jira:fetch_jira_issue call per returned task.

Usage:
    python3 get-in-progress-tasks.py --state-file .specs/{spec_id}/execution-state.json

Output (stdout):
    {
      "in_progress": [
        {
          "task_id":  "sdd.p1.db.1",
          "jira_key": "FD-1234",
          "title":    "Create exclusion table",
          "priority": "P0"
        }
      ],
      "count": 1
    }

Exit codes:
    0 — success (even if count is 0)
    1 — error (missing file, invalid JSON, missing 'tasks' key)
"""

import argparse
import json
import sys
from pathlib import Path

_PRIORITY_ORDER = {"P0": 0, "P1": 1, "P2": 2}


def parse_args():
    parser = argparse.ArgumentParser(
        description="List in-progress tasks from execution-state.json"
    )
    parser.add_argument(
        "--state-file",
        required=True,
        help="Path to execution-state.json",
    )
    return parser.parse_args()


def main():
    args = parse_args()
    state_file = Path(args.state_file)

    if not state_file.exists():
        print(f"Error: {state_file} not found.", file=sys.stderr)
        sys.exit(1)

    try:
        with open(state_file, "r") as f:
            state = json.load(f)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {state_file}: {e}", file=sys.stderr)
        sys.exit(1)
    except OSError as e:
        print(f"Error: Cannot read {state_file}: {e}", file=sys.stderr)
        sys.exit(1)

    if not isinstance(state, dict) or "tasks" not in state:
        print(
            f"Error: {state_file} is not a valid execution-state object",
            file=sys.stderr,
        )
        sys.exit(1)

    in_progress = [
        {
            "task_id": task_id,
            "jira_key": task.get("jira_key"),
            "title": task.get("title", ""),
            "priority": task.get("priority", "P1"),
        }
        for task_id, task in state["tasks"].items()
        if task.get("status") == "in_progress"
    ]

    in_progress.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))

    print(json.dumps({"in_progress": in_progress, "count": len(in_progress)}, indent=2))


if __name__ == "__main__":
    main()
