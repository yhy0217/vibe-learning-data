#!/usr/bin/env python3
"""
parse-spec.py — Extract spec.json metadata for use in downstream steps

Reads spec.json from the given spec directory and outputs all relevant fields
as a flat JSON object to stdout. Run this once in Step 0 and capture the output
to avoid re-reading spec.json across subsequent steps and scripts.

Usage:
    python3 parse-spec.py .specs/{spec_id}/

Output (stdout):
    {
      "spec_id": "20260224-brand-false-oos-nudge",
      "version": "1.0",
      "name": "Brand False OOS Nudge",
      "description": "Adds a nudge to retailers when a brand has false OOS products",
      "jira_key": null,
      "jira_epic_url": null,
      "slack_channel": null,
      "execution_engine": null
    }

Exit codes:
    0 — success
    1 — error (missing file, invalid JSON, missing required fields)
"""

import json
import sys
from pathlib import Path

# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main():
    if len(sys.argv) != 2:
        print(f"Usage: {sys.argv[0]} <spec-dir>", file=sys.stderr)
        sys.exit(1)

    spec_dir = Path(sys.argv[1])

    if not spec_dir.is_dir():
        print(f"Error: Spec directory not found: {spec_dir}", file=sys.stderr)
        sys.exit(1)

    spec_json_path = spec_dir / "spec.json"
    if not spec_json_path.exists():
        print(f"Error: spec.json not found in {spec_dir}", file=sys.stderr)
        sys.exit(1)

    try:
        with open(spec_json_path, "r") as f:
            data = json.load(f)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)
    except OSError as e:
        print(f"Error: Cannot read {spec_json_path}: {e}", file=sys.stderr)
        sys.exit(1)

    if not isinstance(data, dict):
        print("Error: spec.json is not a JSON object", file=sys.stderr)
        sys.exit(1)

    # Validate required top-level fields
    for field in ("version", "id", "spec"):
        if field not in data:
            print(f"Error: spec.json missing required field: {field}", file=sys.stderr)
            sys.exit(1)

    spec = data["spec"]
    if not isinstance(spec, dict):
        print("Error: spec.json 'spec' field is not an object", file=sys.stderr)
        sys.exit(1)

    # Validate required spec fields
    for field in ("name", "description"):
        if field not in spec:
            print(
                f"Error: spec.json missing required field: spec.{field}",
                file=sys.stderr,
            )
            sys.exit(1)

    execution_engine = data.get("execution_engine")
    if execution_engine is not None and (
        not isinstance(execution_engine, str)
        or execution_engine not in ("orca", "samurai")
    ):
        execution_engine = None

    output = {
        "spec_id": data["id"],
        "version": data["version"],
        "name": spec["name"],
        "description": spec["description"],
        "jira_key": spec.get("jira_key"),
        "jira_epic_url": spec.get("jira_epic_url"),
        "slack_channel": spec.get("slack_channel"),
        "execution_engine": execution_engine,
    }

    print(json.dumps(output, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
