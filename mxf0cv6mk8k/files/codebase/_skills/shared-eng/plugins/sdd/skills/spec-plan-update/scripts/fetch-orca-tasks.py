#!/usr/bin/env python3
"""Fetch the full task map of the SDD spec's Orca Plan.

Thin CLI wrapper around :func:`_orca_client.fetch_orca_tasks`. The
shared client invokes ``faire orca --agent --json plan show <plan_id>
--view=sdd`` to retrieve the flat SDD task map shape -- see
``_orca_client.py`` and ``spec-apply/scripts/schemas/sdd-task-map.schema.json``
for the schema contract.

Plan ID resolution::

    plan_id = strip(YYYYMMDD-) from spec.json `id` field
    (mirrors `plan_id()` in Orca's convert_handoff_to_plan.py)

    Example: spec_id "20260601-auth-cutover" -> plan_id "auth-cutover"

Override with ``--plan-id <id>`` if the spec's plan was loaded under a
custom ID.

Output (default: write to ``.specs/{spec_id}/.local/spec-plan-update/orca-tasks.json``)::

    {"spec": {"id": "...", "name": "..."}, "tasks": {"<sdd_task_id>": {...}}}

Usage::

    python3 fetch-orca-tasks.py --spec-dir .specs/{spec_id}
    python3 fetch-orca-tasks.py --spec-dir .specs/{spec_id} --output -
    python3 fetch-orca-tasks.py --plan-id custom-plan-id --output -

Exit codes:

* ``0`` — success
* ``1`` — faire CLI not on PATH, command failed, malformed JSON, plan not
  found, or schema drift.

Auth: an active Faire SSO session is required for the remote sandbox. If
the underlying CLI returns a non-zero exit because of an expired session,
the error is surfaced verbatim — re-run after ``faire sso``.

Dependencies: stdlib only.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from _orca_client import fetch_orca_tasks, plan_id_from_spec_id
from _path_helpers import add_path_flags, validate_spec_dir

__all__ = [
    "fetch_orca_tasks",
    "plan_id_from_spec_id",
]


def _read_spec_id(spec_dir: Path) -> str:
    """Read ``id`` from ``spec.json`` inside ``spec_dir``."""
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


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--faire-bin",
        default="faire",
        help=(
            "Path to the faire CLI (default: 'faire' on PATH). The script "
            "always invokes `<faire-bin> orca --agent --json plan show "
            "<plan-id>` against the remote sandbox; an active Faire SSO "
            "session is required."
        ),
    )
    parser.add_argument(
        "--plan-id",
        default=None,
        help=(
            "Orca plan id override. When omitted, derived from spec.json `id` "
            "by stripping the leading YYYYMMDD- date prefix (mirrors Orca's "
            "convert_handoff_to_plan.py plan_id() helper). Required when "
            "--spec-dir is not set."
        ),
    )
    parser.add_argument(
        "--output",
        default=None,
        help=(
            "Path to write the projected task map. Defaults to "
            "<spec-dir>/.local/spec-plan-update/orca-tasks.json. Pass '-' to "
            "write to stdout."
        ),
    )
    add_path_flags(parser)
    args = parser.parse_args()

    if args.spec_dir is None and args.output != "-":
        print(
            "Error: --spec-dir is required unless --output - is set",
            file=sys.stderr,
        )
        sys.exit(1)

    plan_id = args.plan_id
    if plan_id is None:
        if args.spec_dir is None:
            print(
                "Error: --plan-id is required when --spec-dir is not provided",
                file=sys.stderr,
            )
            sys.exit(1)
        try:
            spec_id = _read_spec_id(validate_spec_dir(args.spec_dir))
        except RuntimeError as e:
            print(f"Error: {e}", file=sys.stderr)
            sys.exit(1)
        plan_id = plan_id_from_spec_id(spec_id)

    try:
        projected = fetch_orca_tasks(plan_id, faire_bin=args.faire_bin)
    except (RuntimeError, ValueError) as e:
        print(f"Error: {e}", file=sys.stderr)
        sys.exit(1)

    serialized = json.dumps(projected, indent=2, ensure_ascii=False) + "\n"

    if args.output == "-":
        sys.stdout.write(serialized)
        return

    if args.output:
        out_path = Path(args.output)
    else:
        spec_dir = validate_spec_dir(args.spec_dir)
        out_path = spec_dir / ".local" / "spec-plan-update" / "orca-tasks.json"

    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(serialized, encoding="utf-8")
    print(f"✅ Wrote {out_path}")


if __name__ == "__main__":
    main()
