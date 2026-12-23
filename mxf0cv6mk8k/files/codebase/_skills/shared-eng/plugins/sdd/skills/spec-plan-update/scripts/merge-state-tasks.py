#!/usr/bin/env python3
r"""
merge-state-tasks.py — Add or replace task entries in execution-state.json

Unlike update-state.py (which only patches existing keys), this merges new task
IDs into state["tasks"] for spec-plan-update successor tasks.

Usage:
    python3 merge-state-tasks.py --spec-dir .specs/{id} --tasks new-tasks.json

new-tasks.json: { "P1.BE.2.v2": { ... full task_record ... }, ... }
"""

from __future__ import annotations

import argparse
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir

try:
    from jsonschema import ValidationError as JSValidationError
    from jsonschema import validate as jsonschema_validate
except ImportError:
    print(
        "Error: jsonschema not installed. Run: pip install jsonschema", file=sys.stderr
    )
    sys.exit(1)


def find_schema() -> dict | None:
    candidate = (
        Path(__file__).resolve().parent.parent.parent
        / "spec-apply"
        / "state-schema.json"
    )
    if candidate.exists():
        with open(candidate) as f:
            return json.load(f)
    return None


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Merge new task records into execution-state.json"
    )
    parser.add_argument("--tasks", required=True, help="JSON map of task_id → record")
    add_path_flags(parser)
    args = parser.parse_args()

    if args.spec_dir is None:
        print("Error: --spec-dir is required", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)
    state_file = spec_dir / "execution-state.json"
    if not state_file.exists():
        print(f"Error: {state_file} not found", file=sys.stderr)
        sys.exit(1)

    with open(state_file) as f:
        state = json.load(f)
    with open(args.tasks) as f:
        new_tasks = json.load(f)
    if not isinstance(new_tasks, dict):
        print("Error: tasks file must be a JSON object", file=sys.stderr)
        sys.exit(1)

    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    for tid, rec in new_tasks.items():
        if not isinstance(rec, dict):
            print(f"Error: task {tid} must be an object", file=sys.stderr)
            sys.exit(1)
        state["tasks"][tid] = rec
        state["tasks"][tid]["last_synced_at"] = now

    state["last_synced_at"] = now

    schema = find_schema()
    if schema:
        try:
            jsonschema_validate(instance=state, schema=schema)
        except JSValidationError as e:
            print(f"❌ Schema validation failed: {e.message}", file=sys.stderr)
            sys.exit(1)

    state_file.write_text(json.dumps(state, indent=2, ensure_ascii=False) + "\n")
    print(f"✅ Merged {len(new_tasks)} task(s) into {state_file}")


if __name__ == "__main__":
    main()
