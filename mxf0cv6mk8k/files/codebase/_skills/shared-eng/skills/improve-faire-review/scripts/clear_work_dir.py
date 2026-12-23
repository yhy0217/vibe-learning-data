#!/usr/bin/env python3
"""Profile adapter: start a self-improvement run from an empty per-skill work directory.

Every later op writes under `<work-dir>/<skill-id>/` (eval plan, run copies, verdicts,
patch, evidence). Leftovers from an earlier run would otherwise look like evidence: a
stale `verdicts/run3.json` or `runs.json` could make a new attempt read as proven. This
removes that directory and recreates it empty. It refuses anything that is not a plain
subdirectory: the working directory itself or an ancestor of it, a filesystem root, or a
directory holding a `.git`.

Stdout: {"dir": "<absolute path>", "removed": bool}
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path


def target_dir(work_dir: Path, skill_id: str) -> Path:
    if not skill_id or "/" in skill_id or skill_id in {".", ".."}:
        sys.exit(f"--skill-id must be a plain directory name, got {skill_id!r}")
    target = (work_dir / skill_id).resolve()
    cwd = Path.cwd().resolve()
    if target == cwd or target in cwd.parents or target.parent == target:
        sys.exit(f"Refusing to clear {target}: it contains the working directory")
    if (target / ".git").exists():
        sys.exit(f"Refusing to clear {target}: it is a git checkout")
    return target


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument(
        "--work-dir", required=True, type=Path, help="the profile's work_dir"
    )
    ap.add_argument("--skill-id", required=True, help="subdirectory to reset")
    args = ap.parse_args(argv)
    target = target_dir(args.work_dir, args.skill_id)
    removed = target.exists()
    if removed:
        shutil.rmtree(target)
    target.mkdir(parents=True)
    print(json.dumps({"dir": str(target), "removed": removed}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
