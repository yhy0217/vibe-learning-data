#!/usr/bin/env python3
"""Diff the Orca Plan task map against the local tasks.md task map.

Inputs:
  --orca-tasks  Path to the JSON written by fetch-orca-tasks.py (a dict with
                {plan, tasks: {<task_id>: {...}}}). For backward compatibility
                this script reads only the `tasks` key, so legacy outputs that
                still use the `milestone` envelope key continue to work.
  --spec-dir    Spec directory; tasks.md is parsed via spec-apply's
                parse-tasks.py to produce the local flat task map.

Output (stdout JSON):

    {
      "orca_only": [
        {"task_id": "P2.NEW.1", "title": "...", "status": "pending"}
      ],
      "local_only": [
        {"task_id": "P1.OLD.5"}
      ],
      "modified": [
        {
          "task_id": "P1.BE.1",
          "field_diffs": {
            "title":      {"local": "old", "orca": "new"},
            "depends_on": {"local": ["P1.DB.1"], "orca": ["P1.DB.1", "P1.DB.2"]}
          }
        }
      ],
      "matching": ["P1.DB.1", "P1.FE.1"],
      "is_empty": false
    }

Diffable fields (exact match): title, description, depends_on, repo, phase_id,
group_id. `status` and `code_pointers` are NOT diffed:
  - status is a runtime concern handled by partition-state.py later.
  - code_pointers schemas differ between Orca's filesystem-pointer style and
    local's natural-language pointer style; comparing them produces noisy
    false positives. Keep them out of the diff in v1.

`deployment_unit`, `bridge_task_type`, `pr_urls`, and `priority` are also
ignored. They are either local-only metadata or derivable / non-canonical.

Exit codes:
  0 — diff JSON emitted (always, even when both sides are empty)
  1 — input parse error (orca-tasks JSON unreadable, parse-tasks failed, etc.)

Dependencies: stdlib only.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path
from typing import Any

from _path_helpers import add_path_flags, validate_spec_dir

DIFFABLE_FIELDS = (
    "title",
    "description",
    "depends_on",
    "repo",
    "phase_id",
    "group_id",
)


def _parse_local_tasks(spec_dir: Path) -> dict[str, dict[str, Any]]:
    """Run spec-apply's parse-tasks.py and return its flat task map."""
    parse_tasks = (
        Path(__file__).resolve().parent.parent.parent
        / "spec-apply"
        / "scripts"
        / "parse-tasks.py"
    )
    result = subprocess.run(
        [sys.executable, str(parse_tasks), "--spec-dir", str(spec_dir)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"parse-tasks.py failed (exit {result.returncode}): "
            f"{result.stderr.strip() or result.stdout.strip()}"
        )
    payload = json.loads(result.stdout)
    tasks = payload.get("tasks") or {}
    if not isinstance(tasks, dict):
        raise RuntimeError("parse-tasks.py returned non-dict tasks")
    return tasks


def _coerce_for_compare(field: str, value: Any) -> Any:
    """Normalize a single field value before equality comparison.

    `depends_on` order is significant in tasks.md but Orca may emit it sorted;
    compare as sorted lists so order alone doesn't trigger a false positive.
    `phase_id` and `group_id` may be int or str across the two sides; coerce
    to string so `1 == "1"` doesn't surface as a diff.
    `repo` is wrapped in backticks by the tasks.md table convention but Orca
    returns the bare URL — strip surrounding backticks before comparing.
    """
    if field == "depends_on":
        return sorted(value or [])
    if field in ("phase_id", "group_id"):
        return str(value) if value is not None else ""
    if field == "repo" and isinstance(value, str):
        return value.strip().strip("`").strip()
    if value is None:
        return ""
    return value


def compute_diff(
    orca_tasks: dict[str, dict[str, Any]],
    local_tasks: dict[str, dict[str, Any]],
) -> dict[str, Any]:
    """Compute the structured diff between Orca and local task maps."""
    orca_ids = set(orca_tasks.keys())
    local_ids = set(local_tasks.keys())

    orca_only_ids = sorted(orca_ids - local_ids)
    local_only_ids = sorted(local_ids - orca_ids)
    common_ids = sorted(orca_ids & local_ids)

    orca_only_entries: list[dict[str, Any]] = []
    for tid in orca_only_ids:
        t = orca_tasks[tid]
        orca_only_entries.append(
            {
                "task_id": tid,
                "title": t.get("title", ""),
                "status": t.get("status", "pending"),
            }
        )

    local_only_entries: list[dict[str, Any]] = [
        {"task_id": tid} for tid in local_only_ids
    ]

    modified: list[dict[str, Any]] = []
    matching: list[str] = []
    for tid in common_ids:
        orca_t = orca_tasks[tid]
        local_t = local_tasks[tid]
        field_diffs: dict[str, dict[str, Any]] = {}
        for field in DIFFABLE_FIELDS:
            ov = _coerce_for_compare(field, orca_t.get(field))
            lv = _coerce_for_compare(field, local_t.get(field))
            if ov != lv:
                field_diffs[field] = {
                    "local": local_t.get(field),
                    "orca": orca_t.get(field),
                }
        if field_diffs:
            modified.append({"task_id": tid, "field_diffs": field_diffs})
        else:
            matching.append(tid)

    is_empty = not orca_only_entries and not local_only_entries and not modified

    return {
        "orca_only": orca_only_entries,
        "local_only": local_only_entries,
        "modified": modified,
        "matching": matching,
        "is_empty": is_empty,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--orca-tasks",
        required=True,
        help="Path to orca-tasks.json (output of fetch-orca-tasks.py)",
    )
    add_path_flags(parser)
    args = parser.parse_args()

    if args.spec_dir is None:
        print("Error: --spec-dir is required", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)

    orca_path = Path(args.orca_tasks)
    if not orca_path.is_file():
        print(f"Error: orca tasks file not found: {orca_path}", file=sys.stderr)
        sys.exit(1)

    try:
        orca_payload = json.loads(orca_path.read_text())
    except json.JSONDecodeError as e:
        print(f"Error: could not parse {orca_path}: {e}", file=sys.stderr)
        sys.exit(1)
    orca_tasks = orca_payload.get("tasks") or {}
    if not isinstance(orca_tasks, dict):
        print(f"Error: {orca_path} 'tasks' must be a dict", file=sys.stderr)
        sys.exit(1)

    try:
        local_tasks = _parse_local_tasks(spec_dir)
    except (RuntimeError, json.JSONDecodeError) as e:
        print(f"Error: {e}", file=sys.stderr)
        sys.exit(1)

    diff = compute_diff(orca_tasks, local_tasks)
    print(json.dumps(diff, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
