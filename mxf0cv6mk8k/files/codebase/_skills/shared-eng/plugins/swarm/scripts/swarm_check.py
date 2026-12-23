#!/usr/bin/env python3
"""Deterministic checks for a swarm store's tasks.json and graph.json.

Usage:
  swarm_check.py validate <store> [--drafts]
  swarm_check.py blockers <store> <task-id> [--merged ID ...] [--closed ID ...]
  swarm_check.py ready <store> --status STATUS_JSON --batch-size N [--pilot-size N] [--skip ID ...]

Exit codes: 0 ok / nothing unmet, 1 problems found / unmet blockers, 2 usage or I/O error.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ID_PATTERN = re.compile(r"^[a-z0-9]+(-[a-z0-9]+)*$")
CLEANUP_ID = "cleanup"
STAR = "*"
IN_FLIGHT = {"running", "in_review", "stuck"}
DONE = {"merged", "closed"}
STATUSES = {"not_started"} | IN_FLIGHT | DONE


def load_store(
    store: Path, drafts: bool = False
) -> tuple[list[dict], dict[str, list[str]]]:
    """Load tasks (in order) and the blocker map from a swarm store.

    With drafts, read the planning drafts in plan/ instead of the live files.
    """
    if drafts:
        tasks_path = store / "plan" / "tasks.draft.json"
        graph_path = store / "plan" / "graph.draft.json"
    else:
        tasks_path, graph_path = store / "tasks.json", store / "graph.json"
    tasks = json.loads(tasks_path.read_text())["tasks"]
    graph = json.loads(graph_path.read_text())["tasks"]
    blockers = {
        task_id: entry.get("blocked_by", []) for task_id, entry in graph.items()
    }
    return tasks, blockers


def validate(tasks: list[dict], blockers: dict[str, list[str]]) -> list[str]:
    """Return every problem found in the task list and graph."""
    problems: list[str] = []
    ids = [task.get("id") for task in tasks]
    seen: set[str] = set()
    for task in tasks:
        task_id = task.get("id")
        if not isinstance(task_id, str) or not ID_PATTERN.match(task_id):
            problems.append(f"task id {task_id!r} is not lowercase kebab-case")
            continue
        if task_id in seen:
            problems.append(f"task id {task_id!r} appears more than once in tasks.json")
        seen.add(task_id)
        if not isinstance(task.get("summary"), str) or not task["summary"].strip():
            problems.append(f"{task_id}: missing summary")
        if not isinstance(task.get("params", {}), dict):
            problems.append(f"{task_id}: params must be an object")
        if not isinstance(task.get("touches", []), list):
            problems.append(f"{task_id}: touches must be a list")

    for task_id in seen - blockers.keys():
        problems.append(f"{task_id}: in tasks.json but missing from graph.json")
    for task_id in blockers.keys() - seen:
        problems.append(f"{task_id}: in graph.json but missing from tasks.json")

    for task_id, deps in blockers.items():
        for dep in deps:
            if dep == STAR:
                if task_id != CLEANUP_ID:
                    problems.append(f'{task_id}: only "{CLEANUP_ID}" may use "*"')
            elif dep == task_id:
                problems.append(f"{task_id}: blocks itself")
            elif dep not in seen:
                problems.append(f"{task_id}: blocked by unknown task {dep!r}")

    if CLEANUP_ID in seen and STAR not in blockers.get(CLEANUP_ID, []):
        problems.append(f'"{CLEANUP_ID}" must be blocked by "*"')

    problems.extend(find_cycles(blockers))
    if ids and ids[-1] != CLEANUP_ID and CLEANUP_ID in seen:
        problems.append(f'"{CLEANUP_ID}" should be the last task in tasks.json')
    return problems


def find_cycles(blockers: dict[str, list[str]]) -> list[str]:
    """Report each blocker cycle once, ignoring "*"."""
    state: dict[str, str] = {}
    cycles: list[str] = []

    def visit(node: str, path: list[str]) -> None:
        state[node] = "visiting"
        for dep in blockers.get(node, []):
            if dep == STAR or dep not in blockers:
                continue
            if state.get(dep) == "visiting":
                cycle = path[path.index(dep) :] + [dep]
                cycles.append("cycle: " + " -> ".join(cycle))
            elif dep not in state:
                visit(dep, path + [dep])
        state[node] = "done"

    for node in blockers:
        if node not in state:
            visit(node, [node])
    return cycles


def unmet_blockers(
    task_id: str,
    tasks: list[dict],
    blockers: dict[str, list[str]],
    merged: set[str],
    closed: set[str],
) -> list[str]:
    """Return the blockers of a task that aren't resolved yet.

    A named blocker is resolved only when merged. For "*", every other task must
    be merged or closed.
    """
    unmet: list[str] = []
    for dep in blockers.get(task_id, []):
        if dep == STAR:
            unmet.extend(
                other["id"]
                for other in tasks
                if other["id"] != task_id and other["id"] not in merged | closed
            )
        elif dep not in merged:
            unmet.append(dep)
    return unmet


def ready_tasks(
    tasks: list[dict],
    blockers: dict[str, list[str]],
    status: dict[str, str],
    batch_size: int,
    pilot_size: int,
    skip: frozenset[str] = frozenset(),
) -> list[str]:
    """Return the tasks to start now, in tasks.json order.

    Tasks in ``skip`` (those the coordinator dropped for overlapping files) are
    passed over without taking a batch slot.
    """
    merged = {task_id for task_id, value in status.items() if value == "merged"}
    closed = {task_id for task_id, value in status.items() if value == "closed"}
    task_ids = {task["id"] for task in tasks}
    in_flight = sum(
        1
        for task_id, value in status.items()
        if task_id in task_ids and value in IN_FLIGHT
    )
    pilots = [task["id"] for task in tasks[:pilot_size]]
    pilots_done = all(status.get(task_id) in DONE for task_id in pilots)

    ready: list[str] = []
    for task in tasks:
        task_id = task["id"]
        if in_flight + len(ready) >= batch_size:
            break
        if task_id in skip or status.get(task_id, "not_started") != "not_started":
            continue
        if not pilots_done and task_id not in pilots:
            continue
        if unmet_blockers(task_id, tasks, blockers, merged, closed):
            continue
        ready.append(task_id)
    return ready


def read_status(raw: str) -> dict[str, str]:
    """Read board statuses from inline JSON, a file path, or "-" for stdin."""
    if raw == "-":
        return json.loads(sys.stdin.read())
    if raw.lstrip().startswith("{"):
        return json.loads(raw)
    return json.loads(Path(raw).read_text())


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_validate = sub.add_parser("validate")
    p_validate.add_argument("store", type=Path)
    p_validate.add_argument("--drafts", action="store_true")

    p_blockers = sub.add_parser("blockers")
    p_blockers.add_argument("store", type=Path)
    p_blockers.add_argument("task_id")
    p_blockers.add_argument("--merged", nargs="*", default=[])
    p_blockers.add_argument("--closed", nargs="*", default=[])

    p_ready = sub.add_parser("ready")
    p_ready.add_argument("store", type=Path)
    p_ready.add_argument(
        "--status",
        required=True,
        help="board statuses as inline JSON, a JSON file path, or - for stdin",
    )
    p_ready.add_argument("--batch-size", type=int, required=True)
    p_ready.add_argument("--pilot-size", type=int, default=1)
    p_ready.add_argument(
        "--skip",
        nargs="*",
        default=[],
        help="task ids to pass over without using a batch slot (overlapping files)",
    )

    args = parser.parse_args(argv)
    try:
        tasks, blockers = load_store(args.store, getattr(args, "drafts", False))
    except (OSError, ValueError, KeyError) as error:
        print(f"error: can't read the store: {error}", file=sys.stderr)
        return 2

    if args.command == "validate":
        problems = validate(tasks, blockers)
        for problem in problems:
            print(problem)
        if not problems:
            print("ok")
        return 1 if problems else 0

    if args.command == "blockers":
        if args.task_id not in blockers:
            print(f"error: unknown task {args.task_id!r}", file=sys.stderr)
            return 2
        unmet = unmet_blockers(
            args.task_id, tasks, blockers, set(args.merged), set(args.closed)
        )
        for dep in unmet:
            print(dep)
        return 1 if unmet else 0

    try:
        status = read_status(args.status)
    except (OSError, ValueError) as error:
        print(f"error: can't read the status file: {error}", file=sys.stderr)
        return 2
    unknown = sorted({str(value) for value in status.values() if value not in STATUSES})
    if unknown:
        print(
            f"error: unknown status {', '.join(unknown)}; "
            f"use one of {', '.join(sorted(STATUSES))}",
            file=sys.stderr,
        )
        return 2
    for task_id in ready_tasks(
        tasks,
        blockers,
        status,
        args.batch_size,
        args.pilot_size,
        frozenset(args.skip),
    ):
        print(task_id)
    return 0


if __name__ == "__main__":
    sys.exit(main())
