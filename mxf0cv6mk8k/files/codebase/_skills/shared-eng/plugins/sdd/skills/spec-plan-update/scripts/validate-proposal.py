#!/usr/bin/env python3
"""Validate proposal.json against execution-state and tasks.md deps."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir
from _proposal_lib import ValidationError, validate_proposal_with_deps


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proposal", required=True, help="proposal.json path")
    parser.add_argument(
        "--state-file",
        default=None,
        help="execution-state.json",
    )
    parser.add_argument(
        "--tasks-md",
        default=None,
        help="tasks.md path",
    )
    add_path_flags(parser)
    args = parser.parse_args()

    if args.spec_dir:
        spec_dir = validate_spec_dir(args.spec_dir)
        state_file = (
            Path(args.state_file)
            if args.state_file
            else spec_dir / "execution-state.json"
        )
        tasks_md = Path(args.tasks_md) if args.tasks_md else spec_dir / "tasks.md"
    elif args.state_file and args.tasks_md:
        state_file = Path(args.state_file)
        tasks_md = Path(args.tasks_md)
    else:
        print("Error: --spec-dir or both --state-file and --tasks-md", file=sys.stderr)
        sys.exit(1)

    spec_apply = (
        Path(__file__).resolve().parent.parent.parent / "spec-apply" / "scripts"
    )
    parse_tasks = spec_apply / "parse-tasks.py"

    with open(args.proposal) as f:
        proposal = json.load(f)
    with open(state_file) as f:
        state = json.load(f)

    result = subprocess.run(
        [sys.executable, str(parse_tasks), str(tasks_md)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        print(result.stderr or result.stdout, file=sys.stderr)
        sys.exit(1)
    task_map = json.loads(result.stdout)
    tasks = task_map.get("tasks", {})
    task_ids = set(tasks.keys())
    task_deps = {tid: list(t.get("depends_on") or []) for tid, t in tasks.items()}

    try:
        validate_proposal_with_deps(proposal, state, task_ids, task_deps)
    except ValidationError as e:
        print(f"❌ {e}", file=sys.stderr)
        sys.exit(1)

    print("✅ Proposal is valid")


if __name__ == "__main__":
    main()
