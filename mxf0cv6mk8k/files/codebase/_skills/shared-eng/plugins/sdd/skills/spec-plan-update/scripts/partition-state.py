#!/usr/bin/env python3
"""Partition execution-state tasks into frozen, replaceable, mutable, other.

Default behavior reads ``.specs/{id}/execution-state.json`` (Samurai/JIRA
flow). Other engines can provide a projected SDD task map with the same
``tasks`` shape, and this script builds a synthetic state on the fly so
downstream validation and apply steps can use the same partitioning rules.

Statuses are consumed in the SDD partition vocabulary:
``completed`` / ``in_progress`` / ``pending`` / ``failed``.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

from _orca_client import fetch_orca_tasks, plan_id_from_spec_id
from _path_helpers import add_path_flags, validate_spec_dir
from _proposal_lib import partition_by_status

_PARTITION_VALUES: frozenset[str] = frozenset(
    {"completed", "in_progress", "pending", "failed"}
)


def _read_spec_id(spec_dir: Path) -> str:
    """Read ``id`` from ``spec.json`` inside ``spec_dir`` (matches fetch-orca-tasks)."""
    spec_path = spec_dir / "spec.json"
    if not spec_path.is_file():
        raise RuntimeError(f"spec.json not found: {spec_path}")
    try:
        data = json.loads(spec_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        raise RuntimeError(f"could not parse {spec_path}: {e}") from e
    if not isinstance(data, dict):
        raise RuntimeError(f"{spec_path} root must be a JSON object")
    sid = data.get("id") or data.get("spec_id")
    if not isinstance(sid, str) or not sid:
        raise RuntimeError(f"{spec_path} missing string 'id' field")
    return sid


def build_orca_state(projected: dict[str, Any]) -> dict[str, Any]:
    """Build a minimal synthetic execution-state dict from a projected task map.

    Takes the full output of :func:`fetch_orca_tasks` (``{"spec": ...,
    "tasks": {sdd_id: {...}}}``) and reduces it to the shape
    ``partition_by_status`` consumes: ``{"tasks": {sdd_id: {"status":
    <category>}}}`` where ``<category>`` is one of
    ``completed``/``in_progress``/``pending``/``failed``.

    Providers resolve each task's ``status`` to the partition vocabulary,
    so this function just copies it through. Tasks with an unrecognized
    status fall back to ``pending`` so partition treats them as mutable
    rather than aborting the pipeline.

    Only ``status`` is populated. Downstream consumers in the Orca branch
    (``validate-proposal.py``, ``apply-proposal.py``) read state via
    ``partition_by_status()`` and ``state["tasks"][tid].get("jira_key")`` —
    only the former is needed here; ``jira_key`` is null and irrelevant for
    Orca specs.
    """
    tasks_in = projected.get("tasks") if isinstance(projected, dict) else None
    if not isinstance(tasks_in, dict):
        return {"tasks": {}}

    tasks_out: dict[str, dict[str, str]] = {}
    for tid, task in tasks_in.items():
        if not isinstance(tid, str) or not tid:
            continue
        raw_status = task.get("status") if isinstance(task, dict) else None
        if isinstance(raw_status, str) and raw_status in _PARTITION_VALUES:
            status = raw_status
        else:
            status = "pending"
        tasks_out[tid] = {"status": status}
    return {"tasks": tasks_out}


def _query_orca_state(faire_bin: str, plan_id: str) -> dict[str, Any]:
    """Fetch the Plan via :func:`fetch_orca_tasks` and project to synthetic state."""
    projected = fetch_orca_tasks(plan_id, faire_bin=faire_bin)
    return build_orca_state(projected)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--state-file",
        default=None,
        help="Path to execution-state.json (Samurai/JIRA flow only)",
    )
    parser.add_argument(
        "--engine",
        choices=["samurai", "orca"],
        default="samurai",
        help=(
            "Execution engine. Samurai reads execution-state.json; orca "
            "fetches the live Plan via `_orca_client.fetch_orca_tasks` "
            "(`faire orca --agent --json plan show <plan-id> --view=sdd`, "
            "remote sandbox) and writes a "
            "transient state snapshot under "
            ".local/spec-plan-update/orca-state-snapshot.json."
        ),
    )
    parser.add_argument(
        "--faire-bin",
        default="faire",
        help=(
            "Path to the faire CLI (default: 'faire' on PATH; --engine orca "
            "only). Invoked as `<faire-bin> orca --agent --json plan show "
            "<plan-id> --view=sdd` against the remote sandbox; an active "
            "Faire SSO session is required."
        ),
    )
    parser.add_argument(
        "--plan-id",
        default=None,
        help=(
            "Orca plan id override (--engine orca only). When omitted, "
            "derived from spec.json `id` by stripping the leading YYYYMMDD- "
            "date prefix."
        ),
    )
    parser.add_argument(
        "--snapshot-out",
        default=None,
        help=(
            "Path to write the synthetic Orca state snapshot. Defaults to "
            "<spec-dir>/.local/spec-plan-update/orca-state-snapshot.json. "
            "Only used when --engine orca."
        ),
    )
    add_path_flags(parser)
    args = parser.parse_args()

    if args.engine == "orca":
        if args.spec_dir is None:
            print("Error: --spec-dir is required for --engine orca", file=sys.stderr)
            sys.exit(1)
        spec_dir = validate_spec_dir(args.spec_dir)

        plan_id = args.plan_id
        if plan_id is None:
            try:
                spec_id = _read_spec_id(spec_dir)
            except RuntimeError as e:
                print(f"Error: {e}", file=sys.stderr)
                sys.exit(1)
            plan_id = plan_id_from_spec_id(spec_id)

        try:
            state = _query_orca_state(args.faire_bin, plan_id)
        except (RuntimeError, ValueError) as e:
            print(f"Error: {e}", file=sys.stderr)
            sys.exit(1)

        snapshot_path = (
            Path(args.snapshot_out)
            if args.snapshot_out
            else spec_dir / ".local" / "spec-plan-update" / "orca-state-snapshot.json"
        )
        snapshot_path.parent.mkdir(parents=True, exist_ok=True)
        snapshot_path.write_text(json.dumps(state, indent=2, ensure_ascii=False) + "\n")
    else:
        if args.spec_dir is not None:
            spec_dir = validate_spec_dir(args.spec_dir)
            state_file = (
                Path(args.state_file)
                if args.state_file
                else spec_dir / "execution-state.json"
            )
        elif args.state_file:
            state_file = Path(args.state_file)
        else:
            print("Error: provide --state-file or --spec-dir", file=sys.stderr)
            sys.exit(1)

        if not state_file.exists():
            print(f"Error: {state_file} not found", file=sys.stderr)
            sys.exit(1)

        with open(state_file) as f:
            state = json.load(f)

    out = partition_by_status(state)
    print(json.dumps(out, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
