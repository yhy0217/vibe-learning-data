#!/usr/bin/env python3
r"""
persist-execution-engine.py — Write `execution_engine` field on spec.json

Persists which execution engine the spec is using (`orca` or `samurai`) so that
downstream skills (e.g. spec-plan-update) can branch on the value without
re-detecting from external signals.

All other fields in spec.json are preserved; only the top-level
`execution_engine` key is added or updated.

Usage:
    python3 persist-execution-engine.py \\
        --spec-dir .specs/{spec_id}/ \\
        --engine orca   # or samurai

Exit codes:
    0 — success
    1 — error (missing directory, missing/invalid spec.json, write error, bad engine)
"""

import argparse
import json
import sys
from pathlib import Path

VALID_ENGINES = ("orca", "samurai")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Persist execution_engine field on spec.json",
    )
    parser.add_argument(
        "--spec-dir",
        required=True,
        help="Path to the spec directory (.specs/{spec_id}/)",
    )
    parser.add_argument(
        "--engine",
        required=True,
        choices=VALID_ENGINES,
        help="Execution engine: 'orca' (when --orca was passed to spec-apply) or 'samurai'",
    )
    return parser.parse_args()


def main() -> None:
    args = parse_args()

    spec_dir = Path(args.spec_dir)
    if not spec_dir.is_dir():
        print(f"Error: Spec directory not found: {spec_dir}", file=sys.stderr)
        sys.exit(1)

    spec_json_path = spec_dir / "spec.json"
    if not spec_json_path.exists():
        print(f"Error: spec.json not found in {spec_dir}", file=sys.stderr)
        sys.exit(1)

    try:
        with open(spec_json_path, "r") as f:
            spec_json = json.load(f)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)
    except OSError as e:
        print(f"Error: Cannot read {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)

    if not isinstance(spec_json, dict):
        print(f"Error: {spec_json_path} is not a JSON object", file=sys.stderr)
        sys.exit(1)

    spec_json["execution_engine"] = args.engine

    try:
        with open(spec_json_path, "w") as f:
            json.dump(spec_json, f, indent=2, ensure_ascii=False)
            f.write("\n")
    except OSError as e:
        print(f"Error: Cannot write {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)

    print(f'✅ Set execution_engine to "{args.engine}" in {spec_json_path}')


if __name__ == "__main__":
    main()
