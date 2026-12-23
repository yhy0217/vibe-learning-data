#!/usr/bin/env python3
"""Apply a validated proposal: emit updated task map JSON and state merge JSON."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir
from _proposal_lib import (
    ValidationError,
    apply_proposal_to_task_map,
    build_orca_mutations,
    validate_proposal_with_deps,
)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proposal", required=True)
    parser.add_argument(
        "--out-tasks-json", required=True, help="Write flat task map JSON"
    )
    parser.add_argument(
        "--out-state-merge", required=True, help="Write full state merge JSON"
    )
    parser.add_argument(
        "--out-state-patch",
        required=True,
        help="Patches for existing task IDs (update-state.py)",
    )
    parser.add_argument(
        "--out-new-tasks",
        required=True,
        help="Full records for new task IDs (merge-state-tasks.py)",
    )
    parser.add_argument("--out-jira-actions", required=True)
    parser.add_argument(
        "--out-orca-mutations",
        default=None,
        help=(
            "Optional path. When set, emit a flat list of Orca mutations "
            "(action: edit/delete/add with task slugs and fields) for the "
            "SKILL.md Step 6 Orca branch to execute against the remote Plan "
            "via `faire orca --agent task edit/delete` and "
            "`faire orca --agent add`."
        ),
    )
    parser.add_argument(
        "--plan-id",
        default=None,
        help=(
            "Orca plan id, embedded in the --out-orca-mutations output and "
            "in `add` mutations. Required when --out-orca-mutations is set."
        ),
    )
    parser.add_argument("--state-file", default=None)
    add_path_flags(parser)
    args = parser.parse_args()

    if args.spec_dir:
        spec_dir = validate_spec_dir(args.spec_dir)
        state_file = (
            Path(args.state_file)
            if args.state_file
            else spec_dir / "execution-state.json"
        )
        tasks_md = spec_dir / "tasks.md"
    elif args.state_file:
        state_file = Path(args.state_file)
        print("Error: --spec-dir required for tasks.md resolution", file=sys.stderr)
        sys.exit(1)
    else:
        print("Error: --spec-dir required", file=sys.stderr)
        sys.exit(1)

    spec_apply = (
        Path(__file__).resolve().parent.parent.parent / "spec-apply" / "scripts"
    )
    parse_tasks = spec_apply / "parse-tasks.py"

    with open(args.proposal) as f:
        proposal = json.load(f)
    with open(state_file) as f:
        state = json.load(f)
    existing_ids = set((state.get("tasks") or {}).keys())

    result = subprocess.run(
        [sys.executable, str(parse_tasks), str(tasks_md)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        print(result.stderr or result.stdout, file=sys.stderr)
        sys.exit(1)
    parsed = json.loads(result.stdout)
    flat = parsed.get("tasks", {})
    task_ids = set(flat.keys())
    task_deps = {tid: list(t.get("depends_on") or []) for tid, t in flat.items()}

    try:
        validate_proposal_with_deps(proposal, state, task_ids, task_deps)
        applied = apply_proposal_to_task_map(proposal, flat, state)
    except ValidationError as e:
        print(f"❌ {e}", file=sys.stderr)
        sys.exit(1)

    Path(args.out_tasks_json).write_text(
        json.dumps(applied.task_map_flat, indent=2, ensure_ascii=False) + "\n"
    )
    Path(args.out_state_merge).write_text(
        json.dumps(applied.state_merge, indent=2, ensure_ascii=False) + "\n"
    )
    patch = {k: v for k, v in applied.state_merge.items() if k in existing_ids}
    new_tasks = {k: v for k, v in applied.state_merge.items() if k not in existing_ids}
    Path(args.out_state_patch).write_text(
        json.dumps(patch, indent=2, ensure_ascii=False) + "\n"
    )
    Path(args.out_new_tasks).write_text(
        json.dumps(new_tasks, indent=2, ensure_ascii=False) + "\n"
    )
    Path(args.out_jira_actions).write_text(
        json.dumps(applied.jira_actions, indent=2, ensure_ascii=False) + "\n"
    )

    if args.out_orca_mutations:
        if not args.plan_id:
            print(
                "Error: --plan-id is required when --out-orca-mutations is set",
                file=sys.stderr,
            )
            sys.exit(1)
        orca_mutations = build_orca_mutations(
            proposal,
            plan_id=args.plan_id,
            task_map_after=applied.task_map_flat,
            group_map=parsed.get("groups") or {},
        )
        out_path = Path(args.out_orca_mutations)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(
            json.dumps(orca_mutations, indent=2, ensure_ascii=False) + "\n"
        )

    print("✅ Wrote task map, state merge, and JIRA action hints")


if __name__ == "__main__":
    main()
