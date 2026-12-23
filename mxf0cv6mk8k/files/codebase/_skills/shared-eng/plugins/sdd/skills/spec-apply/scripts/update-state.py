#!/usr/bin/env python3
r"""
update-state.py — Apply task updates to execution-state.json

Reads execution-state.json, merges per-task field patches from an updates file,
refreshes last_synced_at to the current UTC time, validates the result against
state-schema.json, and writes it back.

Only the fields provided in the updates file are changed; all other task fields
are preserved. last_synced_at is always refreshed regardless of the updates.

Usage:
    python3 update-state.py \\
        --state-file .specs/{spec_id}/execution-state.json \\
        --updates updates.json
    python3 update-state.py \\
        --spec-dir .specs/{spec_id} \\
        --updates updates.json

updates.json format — map of task_id → partial task fields to overwrite:
    {
      "sdd.p1.db.1": {
        "status": "in_progress",
        "samurai_request_token": "req-abc123",
        "dispatched_at": "2026-03-02T00:05:00Z"
      },
      "sdd.p1.be.1": {
        "status": "completed",
        "completed_at": "2026-03-02T10:00:00Z"
      }
    }

Exit codes:
    0 — success (execution-state.json updated and schema-valid)
    1 — error (missing files, unknown task IDs, schema violation, etc.)

Dependencies:
    jsonschema  (pip install jsonschema)
"""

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


# ---------------------------------------------------------------------------
# Argument parsing
# ---------------------------------------------------------------------------


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Apply task updates to execution-state.json"
    )
    parser.add_argument(
        "--state-file",
        default=None,
        help="Path to execution-state.json (derived from --spec-dir if not provided)",
    )
    parser.add_argument(
        "--updates",
        required=True,
        help="Path to JSON file mapping task_id → partial task fields to overwrite",
    )
    add_path_flags(parser)
    return parser.parse_args()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def load_json(path: Path):
    try:
        with open(path, "r") as f:
            return json.load(f)
    except OSError as e:
        print(f"Error: Cannot read {path}: {e}", file=sys.stderr)
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {path}: {e}", file=sys.stderr)
        sys.exit(1)


def find_schema() -> dict | None:
    """Locate state-schema.json relative to this script (../state-schema.json)."""
    candidate = Path(__file__).resolve().parent.parent / "state-schema.json"
    if candidate.exists():
        with open(candidate) as f:
            return json.load(f)
    return None


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main() -> None:
    args = parse_args()

    # --spec-dir derives state-file when --state-file is not explicitly given
    if args.spec_dir is not None:
        spec_dir = validate_spec_dir(args.spec_dir)
        state_file = (
            Path(args.state_file)
            if args.state_file
            else spec_dir / "execution-state.json"
        )
    elif args.state_file is not None:
        state_file = Path(args.state_file)
    else:
        print("Error: Provide --state-file or --spec-dir", file=sys.stderr)
        sys.exit(1)

    if not state_file.exists():
        print(f"Error: {state_file} not found.", file=sys.stderr)
        sys.exit(1)

    state = load_json(state_file)
    if not isinstance(state, dict) or "tasks" not in state:
        print(
            f"Error: {state_file} is not a valid execution-state object",
            file=sys.stderr,
        )
        sys.exit(1)

    updates = load_json(Path(args.updates))
    if not isinstance(updates, dict):
        print("Error: updates file must be a JSON object", file=sys.stderr)
        sys.exit(1)

    # --- Validate task IDs ---
    unknown = set(updates.keys()) - set(state["tasks"].keys())
    if unknown:
        print(
            f"Error: updates reference {len(unknown)} unknown task ID(s):",
            file=sys.stderr,
        )
        for tid in sorted(unknown):
            print(f"  {tid}", file=sys.stderr)
        sys.exit(1)

    # --- Apply per-task patches ---
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    for tid, patch in updates.items():
        if not isinstance(patch, dict):
            print(
                f"Error: update for task {tid} must be a JSON object", file=sys.stderr
            )
            sys.exit(1)
        state["tasks"][tid].update(patch)
        state["tasks"][tid]["last_synced_at"] = now

    # --- Refresh top-level last_synced_at ---
    state["last_synced_at"] = now

    # --- Validate against schema ---
    schema = find_schema()
    if schema is None:
        print(
            "Warning: state-schema.json not found — skipping schema validation",
            file=sys.stderr,
        )
    else:
        try:
            jsonschema_validate(instance=state, schema=schema)
        except JSValidationError as e:
            path_str = " > ".join(str(p) for p in e.absolute_path)
            print(f"❌ Schema validation failed: {e.message}", file=sys.stderr)
            if path_str:
                print(f"   Path: {path_str}", file=sys.stderr)
            sys.exit(1)
        except Exception as e:
            print(f"❌ Schema validation error: {e}", file=sys.stderr)
            sys.exit(1)

    # --- Write ---
    try:
        with open(state_file, "w") as f:
            json.dump(state, f, indent=2, ensure_ascii=False)
            f.write("\n")
    except OSError as e:
        print(f"Error: Cannot write {state_file}: {e}", file=sys.stderr)
        sys.exit(1)

    print(f"✅ Updated {state_file}")
    print(f"   {len(updates)} task(s) patched  ·  last_synced_at refreshed")


if __name__ == "__main__":
    main()
