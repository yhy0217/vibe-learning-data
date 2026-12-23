#!/usr/bin/env python3
"""Capture the diagnosis step's in-place skill edit as the patch the PR opener lands.

The self-improvement diagnosis op edits the emitting skill's files directly in the checkout
that owns them (acceptEdits). This script turns that working-tree edit into
`--out` (a `git diff` relative to the owner repo), refuses when anything outside
`--skill-dir` changed since `--baseline` (the `snapshot_tree.py` record of the paths
that were already dirty or untracked before the diagnosis ran, none of them inside
`--skill-dir`), and restores the working tree.

Stdout: {"patch": str|null, "files": [...], "lines_changed": n}.
`patch` is null when nothing changed, still with exit 0, so a profile can tell "the
diagnosis made no edit" from a refused edit, which exits 1 like every other error.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import posixpath
import subprocess
import sys
from pathlib import Path


def _git(owner: Path, *args: str) -> str:
    proc = subprocess.run(
        ["git", "-C", str(owner), *args], capture_output=True, text=True, check=False
    )
    if proc.returncode != 0:
        sys.exit(f"`git {' '.join(args)}` failed in {owner}:\n{proc.stderr.strip()}")
    return proc.stdout


def changed_paths(owner: Path) -> list[str]:
    """Modified, added and untracked paths in the working tree, repo-relative.

    A rename or copy contributes both its destination and its source.
    """
    paths: list[str] = []
    entries = iter(
        _git(owner, "status", "--porcelain", "-z", "--untracked-files=all").split("\0")
    )
    for entry in entries:
        if not entry:
            continue
        paths.append(entry[3:])
        if "R" in entry[:2] or "C" in entry[:2]:
            source = next(entries, "")
            if source:
                paths.append(source)
    return paths


def _tree_digest(root: Path) -> str:
    digest = hashlib.sha256()
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames.sort()
        links = [d for d in dirnames if (Path(dirpath) / d).is_symlink()]
        for name in sorted(filenames + links):
            full = Path(dirpath) / name
            digest.update(str(full.relative_to(root)).encode() + b"\0")
            if full.is_symlink():
                digest.update(b"link:" + os.readlink(full).encode())
            else:
                digest.update(full.read_bytes())
            digest.update(b"\0")
    return digest.hexdigest()


def fingerprint(owner: Path, path: str) -> str:
    """Identify a working-tree path's current content: symlink target, file or tree hash, or absence."""
    full = owner / path
    if full.is_symlink():
        return f"link:{os.readlink(full)}"
    if full.is_file():
        return f"sha256:{hashlib.sha256(full.read_bytes()).hexdigest()}"
    if full.is_dir():
        return f"tree:{_tree_digest(full)}"
    return "missing"


def fingerprints(owner: Path) -> dict[str, str]:
    return {path: fingerprint(owner, path) for path in changed_paths(owner)}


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
    ap.add_argument("--out", required=True, type=Path, help="where to write the patch")
    ap.add_argument(
        "--baseline",
        type=Path,
        help="snapshot_tree.py output; paths it lists are ignored unless the diagnosis changed them",
    )
    args = ap.parse_args(argv)
    owner = args.owner.resolve()
    skill_dir = posixpath.normpath(args.skill_dir)

    baseline: dict[str, str] = (
        json.loads(args.baseline.read_text(encoding="utf-8")) if args.baseline else {}
    )
    current = fingerprints(owner)

    def in_skill(path: str) -> bool:
        return posixpath.normpath(path).startswith(f"{skill_dir}/")

    outside = sorted(
        p
        for p in current.keys() | baseline.keys()
        if not in_skill(p) and current.get(p) != baseline.get(p)
    )
    if outside:
        sys.exit(
            f"Refusing: the diagnosis edited files outside `{skill_dir}/`: {', '.join(outside)}"
        )
    changed = sorted(p for p in current if in_skill(p))
    patch = ""
    if changed:
        _git(owner, "add", "-N", "--", skill_dir)
        patch = _git(owner, "diff", "HEAD", "--", skill_dir)
        _git(owner, "reset", "-q", "--", skill_dir)
        _git(owner, "checkout", "--", skill_dir)
        _git(owner, "clean", "-fdq", "--", skill_dir)
    if not patch:
        print(json.dumps({"patch": None, "files": [], "lines_changed": 0}))
        return 0

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(patch, encoding="utf-8")
    lines_changed = sum(
        1
        for line in patch.splitlines()
        if line[:1] in "+-" and not line.startswith(("+++", "---"))
    )
    print(
        json.dumps(
            {
                "patch": str(args.out),
                "files": changed,
                "lines_changed": lines_changed,
            }
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
