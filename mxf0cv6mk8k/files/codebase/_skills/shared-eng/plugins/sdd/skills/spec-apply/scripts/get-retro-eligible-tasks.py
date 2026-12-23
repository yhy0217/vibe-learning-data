#!/usr/bin/env python3
"""
get-retro-eligible-tasks.py — Find completed tasks needing retro review.

Eligible tasks:
- status == "completed"
- pr_urls is a non-empty list
- deviation is missing or null

Usage:
  python3 get-retro-eligible-tasks.py --state-file .specs/{spec_id}/execution-state.json
  python3 get-retro-eligible-tasks.py --spec-dir .specs/{spec_id}

Output (stdout):
  {
    "eligible": ["sdd.p1.db.1"],
    "count": 1,
    "already_reviewed": ["sdd.p1.be.1"],
    "no_pr_data": ["sdd.p1.fe.2"]
  }
"""

import argparse
import json
import sys
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Find completed tasks needing retro review"
    )
    parser.add_argument(
        "--state-file",
        default=None,
        help="Path to execution-state.json (derived from --spec-dir if not provided)",
    )
    add_path_flags(parser)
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


def main() -> None:
    args = parse_args()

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
    tasks = state.get("tasks")
    if not isinstance(tasks, dict):
        print(
            f"Error: {state_file} is not a valid execution-state object",
            file=sys.stderr,
        )
        sys.exit(1)

    eligible: list[str] = []
    already_reviewed: list[str] = []
    no_pr_data: list[str] = []

    for tid, task in tasks.items():
        if not isinstance(task, dict):
            continue

        if task.get("status") != "completed":
            continue

        pr_urls = task.get("pr_urls", [])
        if not isinstance(pr_urls, list) or len(pr_urls) == 0:
            no_pr_data.append(tid)
            continue

        deviation = task.get("deviation", None)
        if deviation is None:
            eligible.append(tid)
        else:
            already_reviewed.append(tid)

    eligible.sort()
    already_reviewed.sort()
    no_pr_data.sort()

    print(
        json.dumps(
            {
                "eligible": eligible,
                "count": len(eligible),
                "already_reviewed": already_reviewed,
                "no_pr_data": no_pr_data,
            },
            indent=2,
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()
