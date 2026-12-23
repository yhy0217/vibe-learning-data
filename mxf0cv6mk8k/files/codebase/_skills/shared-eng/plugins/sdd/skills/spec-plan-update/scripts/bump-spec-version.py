#!/usr/bin/env python3
"""Bump spec.json patch version (e.g. 1.0 -> 1.0.1)."""

from __future__ import annotations

import argparse
import json
import re
import sys

from _path_helpers import add_path_flags, validate_spec_dir


def bump_version(v: str) -> str:
    parts = v.split(".")
    if len(parts) == 2 and parts[0].isdigit() and parts[1].isdigit():
        return f"{parts[0]}.{parts[1]}.1"
    if len(parts) >= 3 and all(p.isdigit() for p in parts):
        return ".".join(parts[:-1] + [str(int(parts[-1]) + 1)])
    # Fallback: append .1
    if re.match(r"^\d+\.\d+$", v):
        return v + ".1"
    return v + ".1"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    add_path_flags(parser)
    args = parser.parse_args()
    if not args.spec_dir:
        print("Error: --spec-dir required", file=sys.stderr)
        sys.exit(1)
    spec_dir = validate_spec_dir(args.spec_dir)
    spec_json = spec_dir / "spec.json"
    if not spec_json.exists():
        print(f"Error: {spec_json} not found", file=sys.stderr)
        sys.exit(1)

    with open(spec_json) as f:
        data = json.load(f)
    old = data.get("version", "1.0")
    new = bump_version(str(old))
    data["version"] = new
    spec_json.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps({"previous_version": old, "version": new}, indent=2))


if __name__ == "__main__":
    main()
