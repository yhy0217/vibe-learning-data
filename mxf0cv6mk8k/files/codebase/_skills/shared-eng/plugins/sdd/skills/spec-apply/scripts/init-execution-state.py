#!/usr/bin/env python3
r"""
init-execution-state.py — Write the spec-level skeleton of execution-state.json

Creates execution-state.json with all spec and JIRA epic metadata but an empty
tasks map. This is a checkpoint immediately after epic creation; subsequent steps
populate the tasks once JIRA story tickets are created.

If execution-state.json already exists and contains all required fields, this
script exits 0 immediately (idempotent).

spec_id and feature are passed as arguments — capture them from parse-spec.py
in Step 0 so that spec.json is not re-read on every subsequent step.

Usage:
    python3 init-execution-state.py \\
        --spec-dir .specs/{spec_id} \\
        --spec-id {spec_id} \\
        --feature "{feature}" \\
        --epic-key FD-100 \\
        --epic-url https://fairewholesale.atlassian.net/browse/FD-100

Exit codes:
    0 — success (skeleton written, or already exists with all required fields)
    1 — error (missing directory, write error, etc.)
"""

import argparse
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

_REQUIRED_KEYS = {
    "version",
    "spec_id",
    "feature",
    "jira_project",
    "jira_epic_key",
    "jira_epic_url",
    "created_at",
    "last_synced_at",
    "tasks",
}


# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------


def parse_args():
    parser = argparse.ArgumentParser(
        description="Write spec-level skeleton of execution-state.json"
    )
    parser.add_argument(
        "--spec-dir",
        required=True,
        help="Path to the spec directory (.specs/{spec_id}/)",
    )
    parser.add_argument(
        "--spec-id",
        required=True,
        help="Spec identifier, e.g. 20260224-brand-false-oos-nudge (from parse-spec.py)",
    )
    parser.add_argument(
        "--feature",
        required=True,
        help="Human-readable feature name, e.g. 'Brand False OOS Nudge' (from parse-spec.py)",
    )
    parser.add_argument(
        "--epic-key",
        required=True,
        help="JIRA epic key returned by create_jira_issue, e.g. FD-100",
    )
    parser.add_argument(
        "--epic-url",
        required=True,
        help="JIRA epic URL returned by create_jira_issue, e.g. https://fairewholesale.atlassian.net/browse/FD-100",
    )
    parser.add_argument(
        "--ticket-creation-mode",
        default="lazy",
        choices=["eager", "lazy"],
        help="Ticket creation strategy: 'eager' creates all tickets upfront, 'lazy' defers deeply-blocked tasks (default: lazy)",
    )
    return parser.parse_args()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def load_json(path: Path) -> dict:
    try:
        with open(path, "r") as f:
            return json.load(f)
    except OSError as e:
        print(f"Error: Cannot read {path}: {e}", file=sys.stderr)
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {path}: {e}", file=sys.stderr)
        sys.exit(1)


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main():
    args = parse_args()
    spec_dir = Path(args.spec_dir)

    if not spec_dir.is_dir():
        print(f"Error: Spec directory not found: {spec_dir}", file=sys.stderr)
        sys.exit(1)

    # --- Return early if a complete skeleton already exists ---
    state_file = spec_dir / "execution-state.json"
    if state_file.exists():
        try:
            existing = load_json(state_file)
            if isinstance(existing, dict) and _REQUIRED_KEYS.issubset(existing.keys()):
                print(
                    f"ℹ️  {state_file} already exists with all required fields — skipping init."
                )
                sys.exit(0)
        except SystemExit:
            pass  # corrupt file — fall through and overwrite

    # --- Build skeleton state ---
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    state = {
        "version": "1.0",
        "spec_id": args.spec_id,
        "feature": args.feature,
        "jira_project": "FD",
        "jira_epic_key": args.epic_key,
        "jira_epic_url": args.epic_url,
        "created_at": now,
        "last_synced_at": now,
        "ticket_creation_mode": args.ticket_creation_mode,
        "tasks": {},
    }

    # --- Write ---
    try:
        with open(state_file, "w") as f:
            json.dump(state, f, indent=2, ensure_ascii=False)
            f.write("\n")
    except OSError as e:
        print(f"Error: Cannot write {state_file}: {e}", file=sys.stderr)
        sys.exit(1)

    print(f"✅ Wrote {state_file}")
    print(
        f"   spec: {args.spec_id}  ·  epic: {args.epic_key}  ·  tasks: (empty — populate with create-initial-execution-state.py)"
    )


if __name__ == "__main__":
    main()
