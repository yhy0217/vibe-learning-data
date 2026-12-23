#!/usr/bin/env python3
"""Serialize tasks.md from a flat task map JSON (output of apply-proposal)."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from _path_helpers import add_path_flags, validate_spec_dir
from _serialize_tasks_lib import serialize_tasks_md


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--task-map", required=True, help="JSON flat task map")
    parser.add_argument("--output", required=True)
    add_path_flags(parser)
    args = parser.parse_args()

    if not args.spec_dir:
        print("Error: --spec-dir required", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)
    tasks_md = spec_dir / "tasks.md"

    with open(args.task_map) as f:
        flat = json.load(f)

    text = serialize_tasks_md(str(tasks_md), flat)
    Path(args.output).write_text(text, encoding="utf-8")
    print(f"✅ Wrote {args.output}")


if __name__ == "__main__":
    main()
