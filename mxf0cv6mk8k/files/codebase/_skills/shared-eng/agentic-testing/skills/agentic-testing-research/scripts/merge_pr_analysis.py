#!/usr/bin/env python3
"""Merge a pr_analysis object (read from stdin as JSON) into an existing pr_context.json,
preserving every existing key.

Refuses to run if the target file doesn't already exist — it never creates that file,
only ever loads and re-dumps it, so it can't silently drop the PR metadata Step 1 wrote.

Usage: merge_pr_analysis.py <path-to-pr_context.json>
"""
import json
import os
import sys
import tempfile
from pathlib import Path


def main() -> None:
    path = Path(sys.argv[1])
    if not path.is_file():
        sys.exit(
            f"{path} does not exist. Run Step 1 (write_pr_context.py) first — "
            "this script only merges into an existing pr_context.json, it never creates one."
        )
    analysis = json.load(sys.stdin)
    if not isinstance(analysis, dict):
        sys.exit(f"pr_analysis must be a JSON object, got {type(analysis).__name__}")
    ctx = json.loads(path.read_text())
    ctx["pr_analysis"] = analysis
    mode = path.stat().st_mode
    fd, tmp_name = tempfile.mkstemp(
        dir=path.parent, prefix=f".{path.name}.", suffix=".tmp"
    )
    os.fchmod(fd, mode)
    with os.fdopen(fd, "w") as f:
        f.write(json.dumps(ctx, indent=2))
    os.replace(tmp_name, path)
    print(json.dumps(list(ctx.keys())))


if __name__ == "__main__":
    main()
