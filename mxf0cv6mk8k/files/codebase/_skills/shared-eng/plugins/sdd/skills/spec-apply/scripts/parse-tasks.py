#!/usr/bin/env python3
"""
parse-tasks.py — Parse tasks.md into a flat JSON task map for spec-apply

Reads tasks.md and sibling spec.json, outputs a deterministic JSON structure:
  - Top-level metadata: spec_id, feature, phase_count, total_tasks
  - tasks: flat map of task_id → {title, priority, depends_on, repo,
                                   description, code_pointers, phase_id, group_id,
                                   bridge_task_type}

Reserved bridge groups emit a `bridge_task_type` discriminator in handoff.json:
  - WEB_API: backend -> frontend web-api codegen sync
  - BF: backfill required before downstream reads
  - RPC_CONFIG: RPC client wiring/configuration before a new RPC call

spec_id and feature come from spec.json (created by /spec-init).
phase_count is derived from the number of parsed phases.

Usage:
    python3 parse-tasks.py <tasks.md>
    python3 parse-tasks.py --spec-dir .specs/{spec_id}
    python3 parse-tasks.py --spec-dir .specs/{spec_id} --output handoff.json

Output:
    JSON to stdout (default), or to --output file

Exit codes:
    0 — success
    1 — error (file not found, missing spec.json, parse error)

Dependencies:
    stdlib only (re, json, pathlib)
"""

import argparse
import json
import sys
from enum import StrEnum
from pathlib import Path
from typing import TypedDict, cast

from _parse_tasks_lib import parse_tasks_md
from _path_helpers import add_path_flags, validate_spec_dir


class SpecConfig(TypedDict):
    name: str


class SpecDoc(TypedDict):
    id: str
    spec: SpecConfig


class ParsedCodePointer(TypedDict, total=False):
    action: str
    target: str
    note: str | None


class ParsedTask(TypedDict, total=False):
    id: str
    title: str
    priority: str
    depends_on: list[str]
    repo: str
    deployment_unit: str
    description: str
    code_pointers: list[ParsedCodePointer]


class ParsedGroup(TypedDict, total=False):
    id: str
    name: str
    tasks: list[ParsedTask]


class ParsedPhase(TypedDict, total=False):
    id: str
    name: str
    groups: list[ParsedGroup]


class ParsedTasksDoc(TypedDict, total=False):
    phases: list[ParsedPhase]


class BridgeTaskType(StrEnum):
    """Reserved bridge task discriminators emitted into handoff.json.

    WEB_API coordinates backend -> frontend web-api codegen.
    BF represents a backfill gate before downstream readers proceed.
    RPC_CONFIG represents RPC client wiring/config needed before a new call.
    """

    WEB_API = "WEB_API"
    BF = "BF"
    RPC_CONFIG = "RPC_CONFIG"


class CodePointer(TypedDict):
    action: str | None
    target: str | None
    note: str | None


class TaskEntry(TypedDict):
    title: str
    priority: str
    depends_on: list[str]
    repo: str
    deployment_unit: str
    description: str
    code_pointers: list[CodePointer]
    phase_id: int | str
    group_id: int | str
    bridge_task_type: BridgeTaskType | None


class PhaseEntry(TypedDict):
    id: int | str
    name: str


class GroupEntry(TypedDict):
    id: int | str
    name: str
    phase_id: int | str


class HandoffDoc(TypedDict):
    spec_id: str
    feature: str
    phase_count: int
    total_tasks: int
    phases: dict[str, PhaseEntry]
    groups: dict[str, GroupEntry]
    tasks: dict[str, TaskEntry]


def _bridge_task_type_for_group(group_id: str) -> BridgeTaskType | None:
    """Return the documented bridge task type for a reserved bridge group id.

    Args:
        group_id: Parsed task group id, for example "WEB_API" or "DB".

    Returns:
        The matching bridge task type when the group id is one of the reserved
        bridge groups:
        - WEB_API: backend -> frontend web-api codegen sync
        - BF: backfill required before downstream reads
        - RPC_CONFIG: RPC client wiring/configuration before a new RPC call
        Otherwise, None.
    """

    try:
        return BridgeTaskType(group_id)
    except ValueError:
        return None


def _load_spec_json(tasks_file: str) -> SpecDoc:
    spec_json_path = Path(tasks_file).parent / "spec.json"
    if not spec_json_path.is_file():
        print(
            f"Error: spec.json not found at {spec_json_path}. Run /spec-init first.",
            file=sys.stderr,
        )
        sys.exit(1)
    try:
        with open(spec_json_path) as f:
            return cast(SpecDoc, json.load(f))
    except (OSError, json.JSONDecodeError) as e:
        print(f"Error: Cannot read {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Parse tasks.md into a flat JSON task map for spec-apply"
    )
    parser.add_argument(
        "tasks_md",
        nargs="?",
        default=None,
        help="Path to tasks.md (positional, for backward compatibility)",
    )
    add_path_flags(parser)
    parser.add_argument(
        "--output",
        "-o",
        default=None,
        help="Write JSON to file instead of stdout",
    )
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

    spec = _load_spec_json(tasks_file)
    spec_id = spec.get("id", "")
    feature = spec.get("spec", {}).get("name", "")

    try:
        parsed = cast(ParsedTasksDoc, parse_tasks_md(tasks_file))
    except OSError as e:
        print(f"Error: Cannot read {tasks_file}: {e}", file=sys.stderr)
        sys.exit(1)

    if not parsed.get("phases"):
        print(
            f"Error: No phases found in {tasks_file}",
            file=sys.stderr,
        )
        sys.exit(1)

    # ---------------------------------------------------------------------------
    # Extract flat task map
    # ---------------------------------------------------------------------------

    task_map: dict[str, TaskEntry] = {}
    errors: list[str] = []

    for phase in parsed.get("phases", []):
        phase_id = phase.get("id")
        if phase_id is None:
            errors.append("Phase missing required id")
            continue
        phase_id_key = str(phase_id)

        for group in phase.get("groups", []):
            group_id = group.get("id")
            if group_id is None:
                errors.append(f"Group in phase {phase_id_key} missing id")
                continue
            group_id_key = str(group_id)

            for task in group.get("tasks", []):
                tid = task.get("id")
                if tid is None:
                    errors.append(
                        f"Task in phase {phase_id_key}, group {group_id_key} missing id"
                    )
                    continue
                tid_str = str(tid)

                # Normalize code_pointers: ensure note is always present (null if absent)
                raw_pointers = task.get("code_pointers", [])
                code_pointers: list[CodePointer] = [
                    {
                        "action": cp.get("action"),
                        "target": cp.get("target"),
                        "note": cp.get("note", None),
                    }
                    for cp in raw_pointers
                ]
                bridge_task_type = _bridge_task_type_for_group(group_id_key)

                task_map[tid_str] = {
                    "title": task.get("title", ""),
                    "priority": task.get("priority", "P1"),
                    "depends_on": task.get("depends_on", []),
                    "repo": task.get("repo", ""),
                    "deployment_unit": task.get("deployment_unit", ""),
                    "description": task.get("description", ""),
                    "code_pointers": code_pointers,
                    "phase_id": phase_id,
                    "group_id": group_id,
                    "bridge_task_type": bridge_task_type,
                }

    if errors:
        for err in errors:
            print(f"Error: {err}", file=sys.stderr)
        sys.exit(1)

    phases_map: dict[str, PhaseEntry] = {}
    groups_map: dict[str, GroupEntry] = {}
    for phase in parsed.get("phases", []):
        phase_id = phase.get("id")
        if phase_id is None:
            continue
        phase_id_key = str(phase_id)
        phases_map[phase_id_key] = {
            "id": phase_id,
            "name": phase.get("name", ""),
        }
        for group in phase.get("groups", []):
            group_id = group.get("id")
            if group_id is None:
                continue
            group_id_key = str(group_id)
            # Group IDs can repeat across phases (e.g., "DB" in P1 and P2),
            # so key by phase + group to avoid silent overwrites.
            group_key = f"{phase_id_key}:{group_id_key}"
            groups_map[group_key] = {
                "id": group_id,
                "name": group.get("name", ""),
                "phase_id": phase_id,
            }

    # ---------------------------------------------------------------------------
    # Output
    # ---------------------------------------------------------------------------

    output: HandoffDoc = {
        "spec_id": spec_id,
        "feature": feature,
        "phase_count": len(parsed["phases"]),
        "total_tasks": len(task_map),
        "phases": phases_map,
        "groups": groups_map,
        "tasks": task_map,
    }

    output_json = json.dumps(output, indent=2, ensure_ascii=False)
    if args.output:
        output_path = Path(args.output)
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(output_json + "\n")
    else:
        print(output_json)


if __name__ == "__main__":
    main()
