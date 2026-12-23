#!/usr/bin/env python3
"""
get-orca-retro-eligible-tasks.py — Find Orca tasks needing retro review.

Orca-flavoured counterpart to ``get-retro-eligible-tasks.py``. Fetches
the live Plan via the shared :mod:`_orca_client` (``faire orca --agent
--json plan show <plan_id> --view=sdd``) to discover completed tasks and
their PR URLs, then emits the same JSON shape so retro-mode.md can treat
both engines symmetrically.

Non-goals:

* Never mutates Orca state.
* Never reads/writes ``execution-state.json`` (Samurai/JIRA flow uses the
  sibling script).

Eligibility:

* Orca task ``status == "completed"``. Orca's SDD view resolves
  ``coding_status`` aliases (``pr_merged``, ``pr_closed``) to the partition
  vocabulary before this script runs, so a single equality check is sufficient.
* At least one GitHub PR URL is associated with the task (from the
  task's top-level ``pr_url`` or ``metadata.code_output.pr_url`` in the
  Plan payload, coerced to ``pr_urls`` by the bridge).
* No deviation_record exists yet in the spec-local cache at
  ``.specs/{spec_id}/.local/spec-apply/deviation-records.json``.

Plan ID resolution: derived from ``spec.json`` ``id`` by stripping the
leading ``YYYYMMDD-`` date prefix. Override with ``--plan-id`` when the
spec's plan was loaded under a custom ID.

Usage::

    python3 get-orca-retro-eligible-tasks.py --spec-dir .specs/{spec_id}

Output (stdout, JSON)::

    {
      "eligible": ["sdd.p1.db.1"],
      "count": 1,
      "already_reviewed": ["sdd.p1.be.1"],
      "no_pr_data": ["sdd.p1.fe.2"],
      "tasks": {
        "sdd.p1.db.1": { "pr_urls": ["https://github.com/Faire/backend/pull/1001"] }
      }
    }

Exit codes:

* ``0`` — eligible list emitted (may be empty).
* ``1`` — ``faire`` CLI not available, command failed, or output could not
  be parsed. Retro is non-blocking, so callers should warn and continue.

Dependencies: stdlib only.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from _orca_client import fetch_orca_tasks, plan_id_from_spec_id
from _path_helpers import add_path_flags, validate_spec_dir


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Find Orca tasks needing retro review")
    add_path_flags(parser)
    parser.add_argument(
        "--faire-bin",
        default="faire",
        help=(
            "Path to the faire CLI (default: 'faire' on PATH). Invoked as "
            "`<faire-bin> orca --agent --json plan show <plan-id> --view=sdd` "
            "against the remote sandbox; an active Faire SSO session is required."
        ),
    )
    parser.add_argument(
        "--plan-id",
        default=None,
        help=(
            "Orca plan id override. When omitted, derived from spec.json "
            "`id` by stripping the leading YYYYMMDD- date prefix (mirrors "
            "Orca's convert_handoff_to_plan.py plan_id() helper)."
        ),
    )
    return parser.parse_args()


def _read_spec_id(spec_dir: Path) -> str:
    """Read ``id`` from ``spec.json`` (matches fetch-orca-tasks._read_spec_id)."""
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


def _load_deviation_cache(spec_dir: Path) -> dict:
    cache_path = spec_dir / ".local" / "spec-apply" / "deviation-records.json"
    if not cache_path.exists():
        return {}
    try:
        with open(cache_path, "r") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except (OSError, json.JSONDecodeError):
        return {}


def _is_completed(status: object) -> bool:
    """Return True when the task's projected status is the completed partition.

    Orca's SDD view resolves all Orca status aliases
    (``pr_merged``, ``pr_closed``, etc.) to the SDD partition value
    ``"completed"`` before this script runs, so a single equality check
    is sufficient.
    """
    return isinstance(status, str) and status == "completed"


def main() -> None:
    args = _parse_args()

    if args.spec_dir is None:
        print("Error: --spec-dir is required for the Orca retro flow", file=sys.stderr)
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
        projected = fetch_orca_tasks(plan_id, faire_bin=args.faire_bin)
    except (RuntimeError, ValueError) as e:
        print(
            f"Error: {e}\nRetro is non-blocking — caller should warn and continue.",
            file=sys.stderr,
        )
        sys.exit(1)

    already_reviewed_map = _load_deviation_cache(spec_dir)

    tasks_map = projected.get("tasks", {}) if isinstance(projected, dict) else {}
    eligible: list[str] = []
    already_reviewed: list[str] = []
    no_pr_data: list[str] = []
    tasks_out: dict[str, dict] = {}

    for sdd_task_id, task in tasks_map.items():
        if not isinstance(sdd_task_id, str) or not sdd_task_id:
            continue
        if not isinstance(task, dict):
            continue
        if not _is_completed(task.get("status")):
            continue

        pr_urls_raw = task.get("pr_urls")
        pr_urls = [url for url in (pr_urls_raw or []) if isinstance(url, str) and url]
        if not pr_urls:
            no_pr_data.append(sdd_task_id)
            continue

        tasks_out[sdd_task_id] = {"pr_urls": pr_urls}

        if sdd_task_id in already_reviewed_map:
            already_reviewed.append(sdd_task_id)
        else:
            eligible.append(sdd_task_id)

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
                "tasks": tasks_out,
            },
            indent=2,
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()
