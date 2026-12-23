#!/usr/bin/env python3
"""
check-dag.py — Validate the dependency graph in tasks.md

Checks for two classes of error that would make the DAG unexecutable:
  1. Dangling references — depends_on lists a task ID that does not exist
  2. Circular dependencies — depends_on chain leads back to itself

Usage:
    python3 check-dag.py <tasks.md>
    python3 check-dag.py --spec-dir .specs/{spec_id}

Output (stdout):
    ✅ DAG is valid. {N} tasks, no cycles, no dangling references.
    — or —
    ❌ Invalid tasks.md: task {A} depends on {B} which does not exist
    ❌ Invalid tasks.md: circular dependency detected between {A} and {B}
    Fix tasks.md and re-run /spec-apply.

Exit codes:
    0 — DAG is valid (safe to proceed)
    1 — one or more errors found (must fix before proceeding)

Dependencies:
    stdlib only (re, pathlib, graphlib)
    graphlib   (stdlib, Python >= 3.9)
"""

import argparse
import re
import sys
from graphlib import CycleError, TopologicalSorter
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir


def parse_tasks_md(path: str) -> list[dict]:
    """Parse tasks.md and return a flat list of {id, depends_on} dicts."""
    with open(path, "r") as f:
        content = f.read()

    # Strip front-matter
    body = content
    fm_match = re.match(r"^---\s*\n.*?\n---\s*\n", content, re.DOTALL)
    if fm_match:
        body = content[fm_match.end() :]

    # Strip HTML comments (<!-- ... -->)
    body = re.sub(r"<!--.*?-->", "", body, flags=re.DOTALL)

    tasks = []

    phase_splits = list(re.finditer(r"^## Phase (\d+):\s*(.+)$", body, re.MULTILINE))
    if not phase_splits:
        return tasks

    for pi, phase_match in enumerate(phase_splits):
        phase_start = phase_match.end()
        phase_end = (
            phase_splits[pi + 1].start() if pi + 1 < len(phase_splits) else len(body)
        )
        phase_body = body[phase_start:phase_end]

        group_splits = list(
            re.finditer(
                r"^### Group:\s*(\w+)\s+[-—–]\s*(.+)$", phase_body, re.MULTILINE
            )
        )

        for gi, group_match in enumerate(group_splits):
            group_start = group_match.end()
            group_end = (
                group_splits[gi + 1].start()
                if gi + 1 < len(group_splits)
                else len(phase_body)
            )
            group_body = phase_body[group_start:group_end]

            task_splits = list(
                re.finditer(r"^#### Task ([\w.-]+):\s*(.+)$", group_body, re.MULTILINE)
            )

            for ti, task_match in enumerate(task_splits):
                task_id = task_match.group(1).strip()
                task_start = task_match.end()
                task_end = (
                    task_splits[ti + 1].start()
                    if ti + 1 < len(task_splits)
                    else len(group_body)
                )
                task_body = group_body[task_start:task_end]

                # Parse depends_on from table
                depends_on = []
                table_rows = re.findall(
                    r"^\|\s*(.+?)\s*\|\s*(.+?)\s*\|$", task_body, re.MULTILINE
                )
                for field, value in table_rows:
                    if field.strip().lower() == "depends on":
                        value = value.strip()
                        if value and value not in ("_(none)_", "(none)", "none", ""):
                            depends_on = [
                                d.strip() for d in value.split(",") if d.strip()
                            ]

                tasks.append({"id": task_id, "depends_on": depends_on})

    return tasks


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Validate the dependency graph in tasks.md"
    )
    parser.add_argument(
        "tasks_md",
        nargs="?",
        default=None,
        help="Path to tasks.md (positional, for backward compatibility)",
    )
    add_path_flags(parser)
    return parser.parse_args()


def main() -> None:
    args = _parse_args()

    # --spec-dir takes precedence over the positional tasks_md argument
    if args.spec_dir is not None:
        spec_dir = validate_spec_dir(args.spec_dir)
        tasks_file = str(spec_dir / "tasks.md")
    elif args.tasks_md is not None:
        tasks_file = args.tasks_md
    else:
        print("Error: No tasks.md path provided", file=sys.stderr)
        print(
            f"Usage: {sys.argv[0]} <tasks.md>  or  {sys.argv[0]} --spec-dir <dir>",
            file=sys.stderr,
        )
        sys.exit(1)

    if not Path(tasks_file).is_file():
        print(f"Error: File not found: {tasks_file}", file=sys.stderr)
        sys.exit(1)

    # ---------------------------------------------------------------------------
    # Parse tasks.md
    # ---------------------------------------------------------------------------

    try:
        tasks = parse_tasks_md(tasks_file)
    except OSError as e:
        print(f"Error: Cannot read {tasks_file}: {e}", file=sys.stderr)
        sys.exit(1)

    known_ids = {t["id"] for t in tasks if "id" in t}
    errors = []

    # ---------------------------------------------------------------------------
    # Check 1: Dangling references
    # ---------------------------------------------------------------------------

    for task in tasks:
        tid = task.get("id", "<unknown>")
        for dep in task.get("depends_on", []):
            if dep not in known_ids:
                errors.append(
                    f"❌ Invalid tasks.md: task {tid} depends on {dep} which does not exist"
                )

    # ---------------------------------------------------------------------------
    # Check 2: Circular dependencies (via graphlib.TopologicalSorter)
    # ---------------------------------------------------------------------------

    graph = {
        t["id"]: {dep for dep in t.get("depends_on", []) if dep in known_ids}
        for t in tasks
        if "id" in t
    }

    try:
        TopologicalSorter(graph).prepare()
    except CycleError as e:
        cycle_nodes = e.args[1]
        a, b = cycle_nodes[0], cycle_nodes[1]
        errors.append(
            f"❌ Invalid tasks.md: circular dependency detected between {a} and {b}"
        )

    # ---------------------------------------------------------------------------
    # Output
    # ---------------------------------------------------------------------------

    if errors:
        for err in errors:
            print(err)
        print("Fix tasks.md and re-run /spec-apply.")
        sys.exit(1)
    else:
        print(
            f"✅ DAG is valid. {len(tasks)} tasks, no cycles, no dangling references."
        )
        sys.exit(0)


if __name__ == "__main__":
    main()
