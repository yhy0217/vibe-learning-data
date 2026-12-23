#!/usr/bin/env python3
"""
compute-ready-tasks.py — Compute ready tasks from execution-state.json

A task is "ready" when its status is "pending" and every task listed in its
depends_on has status "completed".

Reads execution-state.json and writes a JSON summary to stdout. Use this in
both init mode (Step 5) and resume mode (Step 5) to determine which tasks can
be dispatched next.

Usage:
    python3 compute-ready-tasks.py --state-file .specs/{spec_id}/execution-state.json
    python3 compute-ready-tasks.py --spec-dir .specs/{spec_id}

Output (stdout):
    {
      "ready": [
        {
          "id":              "sdd.p1.db.1",
          "title":           "Create false_oos_product_option_exclusion table",
          "priority":        "P0",
          "jira_key":        "FD-1234",
          "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234",
          "repo":            "backend"
        }
      ],
      "counts": {
        "ready":       2,
        "blocked":     3,
        "in_progress": 1,
        "completed":   5,
        "failed":      0,
        "total":       11
      },
      "all_complete": false
    }

Ready tasks are sorted by priority: P0 first, then P1, then P2.
"blocked" = pending tasks that are not yet ready (at least one dep is not completed).
"repo" is the short repository name extracted from the git URL
  (e.g. "git@github.com:Faire/backend.git" → "backend").

Exit codes:
    0 — success
    1 — error (missing file, parse error, etc.)
"""

import argparse
import json
import re
import sys
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir

_PRIORITY_ORDER = {"P0": 0, "P1": 1, "P2": 2}


# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Compute ready tasks from execution-state.json"
    )
    parser.add_argument(
        "--state-file",
        default=None,
        help="Path to execution-state.json (derived from --spec-dir if not provided)",
    )
    add_path_flags(parser)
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


def repo_name(url: str) -> str:
    """Extract short repo name from a git URL.

    git@github.com:Faire/backend.git  → backend
    https://github.com/Faire/ios.git  → ios
    """
    match = re.search(r"[/:]([^/:]+?)(?:\.git)?$", url)
    return match.group(1) if match else url


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main() -> None:
    args = parse_args()

    # --spec-dir derives state-file when --state-file is not explicitly given
    if args.spec_dir is not None:
        spec_dir = validate_spec_dir(args.spec_dir)
        state_file = (
            Path(args.state_file)
            if args.state_file
            else spec_dir / "execution-state.json"
        )
    elif args.state_file is not None:
        state_file = Path(args.state_file)
    else:
        print("Error: Provide --state-file or --spec-dir", file=sys.stderr)
        sys.exit(1)

    if not state_file.exists():
        print(f"Error: {state_file} not found.", file=sys.stderr)
        sys.exit(1)

    state = load_json(state_file)
    if not isinstance(state, dict) or "tasks" not in state:
        print(
            f"Error: {state_file} is not a valid execution-state object",
            file=sys.stderr,
        )
        sys.exit(1)

    tasks = state["tasks"]

    # Build a set of completed task IDs for fast dep-checking
    completed_ids = {tid for tid, t in tasks.items() if t.get("status") == "completed"}

    ready = []
    counts = {
        "ready": 0,
        "blocked": 0,
        "in_progress": 0,
        "completed": 0,
        "failed": 0,
        "cancelled": 0,
    }

    for tid, task in tasks.items():
        status = task.get("status", "pending")

        if status == "completed":
            counts["completed"] += 1
        elif status == "in_progress":
            counts["in_progress"] += 1
        elif status == "failed":
            counts["failed"] += 1
        elif status == "cancelled":
            counts["cancelled"] += 1
        elif status == "pending":
            depends_on = task.get("depends_on", [])
            if all(dep in completed_ids for dep in depends_on):
                counts["ready"] += 1
                ready.append(
                    {
                        "id": tid,
                        "title": task.get("title", ""),
                        "priority": task.get("priority", "P1"),
                        "jira_key": task.get("jira_key"),
                        "jira_ticket_url": task.get("jira_ticket_url"),
                        "repo": repo_name(task.get("repo", "")),
                    }
                )
            else:
                counts["blocked"] += 1

    counts["total"] = sum(counts.values())
    all_complete = counts["completed"] == counts["total"] and counts["total"] > 0

    # Sort ready tasks by priority
    ready.sort(key=lambda t: _PRIORITY_ORDER.get(t["priority"], 99))

    print(
        json.dumps(
            {
                "ready": ready,
                "counts": counts,
                "all_complete": all_complete,
            },
            indent=2,
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()
