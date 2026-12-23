#!/usr/bin/env python3
"""Record the skill owner's dirty and untracked paths before the diagnosis edits anything.

The checkout already holds files the run itself put there: the shared-eng skills the
workflow symlinks into `.agents/skills/` and the diagnostic pass's `.stored_answers/`
artifacts, which a target repo may not ignore. `capture_skill_patch.py --baseline`
reads this snapshot so those paths only count as edits when the diagnosis changes,
adds or removes them. The skill directory itself must be clean, so everything the
diagnosis leaves there is its edit; a dirty skill directory stops the run here,
before the diagnosis spends anything.

Stdout: {"baseline": str, "count": n}
"""

from __future__ import annotations

import argparse
import json
import posixpath
import sys
from pathlib import Path

import capture_skill_patch


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    ap.add_argument(
        "--owner", required=True, type=Path, help="checkout that owns the skill"
    )
    ap.add_argument(
        "--skill-dir", required=True, help="skill directory relative to --owner"
    )
    ap.add_argument(
        "--out", required=True, type=Path, help="where to write the snapshot"
    )
    args = ap.parse_args(argv)
    skill_dir = posixpath.normpath(args.skill_dir)
    snapshot = capture_skill_patch.fingerprints(args.owner.resolve())
    dirty = sorted(
        p for p in snapshot if posixpath.normpath(p).startswith(f"{skill_dir}/")
    )
    if dirty:
        sys.exit(
            f"Refusing: `{skill_dir}/` has uncommitted changes before the diagnosis: {', '.join(dirty)}"
        )
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(
        json.dumps(snapshot, indent=2, sort_keys=True), encoding="utf-8"
    )
    print(json.dumps({"baseline": str(args.out), "count": len(snapshot)}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
