#!/usr/bin/env python3
"""Print the outputs each operation of today's Faire Review profile declares.

faire-agent keeps only an operation's declared `outputs:` on its result, so
those are the only script output keys production's telemetry carries. The
review engine reads them here at run time instead of keeping a copy.

Usage:
    python3 declared_outputs.py [--profile code-review-orchestrator.yaml]

Prints `{"<operation id>": ["<output name>", ...], ...}` to stdout.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

import yaml
from render_prompt import DEFAULT_PROFILE


def declared_outputs(profile: Path = DEFAULT_PROFILE) -> dict[str, list[str]]:
    operations = yaml.safe_load(profile.read_text(encoding="utf-8"))["operations"]
    declared: dict[str, list[str]] = {}
    for op_id, operation in operations.items():
        outputs: Any = (operation or {}).get("outputs") or {}
        if not isinstance(outputs, dict):
            raise ValueError(f"operation {op_id!r}: outputs must be a mapping")
        declared[op_id] = [str(name) for name in outputs]
    return declared


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--profile", type=Path, default=DEFAULT_PROFILE)
    args = parser.parse_args(argv)
    json.dump(declared_outputs(args.profile), sys.stdout)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
