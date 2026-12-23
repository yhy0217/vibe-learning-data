#!/usr/bin/env python3
"""Validate the plan files the model wrote before execute_actions.

summarize_run_outcome.py reads missing or malformed files as empty results, so a
wrong shape undercounts metrics instead of crashing. This check fails the files
before any revert, re-jail or ticket runs.

Usage: validate_plan_files.py --artifacts-path <dir>
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from contracts import (  # noqa: E402
    DEDUPED_RESULTS_SCHEMA,
    REVERT_DISPATCH_PLAN_SCHEMA,
    validate_json_contract,
)

DEFAULT_DEDUPED = "deduped-results.json"
DEFAULT_ACTION_PLAN = "revert-dispatch-plan.json"


def validate_plan_files(artifacts_path: Path) -> list[str]:
    """Return human-readable errors; empty means both files are valid."""
    errors: list[str] = []
    for filename, schema in (
        (DEFAULT_DEDUPED, DEDUPED_RESULTS_SCHEMA),
        (DEFAULT_ACTION_PLAN, REVERT_DISPATCH_PLAN_SCHEMA),
    ):
        path = artifacts_path / filename
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except OSError as error:
            errors.append(f"{filename}: {error}")
            continue
        except ValueError as error:
            errors.append(f"{filename}: malformed JSON: {error}")
            continue
        try:
            validate_json_contract(payload, schema, filename)
        except RuntimeError as error:
            errors.append(str(error))
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate culprit-finder plan files before execute_actions."
    )
    parser.add_argument(
        "--artifacts-path",
        required=True,
        help="Directory containing deduped-results.json and revert-dispatch-plan.json.",
    )
    args = parser.parse_args(argv)
    errors = validate_plan_files(Path(args.artifacts_path))
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print("ok")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
