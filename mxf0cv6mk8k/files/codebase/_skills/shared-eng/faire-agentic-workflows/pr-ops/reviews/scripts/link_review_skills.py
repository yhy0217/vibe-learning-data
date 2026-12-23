#!/usr/bin/env python3
"""
link_review_skills.py — Mount shared-eng skills into a repo checkout for Faire Review.

Used by the local launcher (`reviews/launcher/faire_review.py`) and by the
Buildkite runner in platform-configs, so both review with the same skills.

Sources: `<shared-eng-root>/plugins/*/skills/*`, then the flat
`<shared-eng-root>/skills/*`; the first source of a name wins. Each skill is
symlinked into `.agents/skills`, `.agent/skills` and `.claude/skills` under
`<repo-root>`.

- A source is used only if it resolves strictly inside `<shared-eng-root>` to
  a directory with a `SKILL.md` (CREV-279). `personal` directories are skipped.
- Existing repo entries are never replaced, and nothing is written under a
  repo symlink. A kept entry with a shared skill's name is logged.
- Running it again is a no-op.

Usage:
    python3 link_review_skills.py --shared-eng-root <path> --repo-root <path>

Prints `{"mounted": N, "already_mounted": M, "kept": K, "refused": R}`.
Exit codes: 0 done (warnings included), 1 missing root, 2 usage error or
`--repo-root` inside `--shared-eng-root`.

Stdlib only; compatible with python3.9.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

PERSONAL_DIR = "personal"
TARGET_ROOTS = (
    Path(".agents") / "skills",
    Path(".agent") / "skills",
    Path(".claude") / "skills",
)

Logger = Callable[[str], None]


@dataclass
class LinkResult:
    """Repo-relative link paths by outcome; `refused` holds shared-eng paths."""

    mounted: list[str] = field(default_factory=list)
    already_mounted: list[str] = field(default_factory=list)
    kept: list[str] = field(default_factory=list)
    refused: list[str] = field(default_factory=list)
    skipped_roots: list[str] = field(default_factory=list)

    def counts(self) -> dict[str, int]:
        return {
            "mounted": len(self.mounted),
            "already_mounted": len(self.already_mounted),
            "kept": len(self.kept),
            "refused": len(self.refused),
        }


def _log_stderr(message: str) -> None:
    print(message, file=sys.stderr, flush=True)


def _resolve(path: Path) -> Path | None:
    try:
        return path.resolve()
    except (OSError, RuntimeError):
        return None


def _source_dirs(shared_eng_root: Path) -> list[Path]:
    plugins = shared_eng_root / "plugins"
    dirs = []
    if plugins.is_dir():
        dirs = [
            p / "skills"
            for p in sorted(plugins.iterdir())
            if p.name != PERSONAL_DIR and (p / "skills").is_dir()
        ]
    if (shared_eng_root / "skills").is_dir():
        dirs.append(shared_eng_root / "skills")
    return dirs


def _collect_sources(
    shared_eng_root: Path, result: LinkResult, log: Logger
) -> dict[str, Path]:
    sources: dict[str, Path] = {}
    for source_dir in _source_dirs(shared_eng_root):
        for entry in sorted(source_dir.iterdir()):
            if entry.name.startswith(".") or entry.name == PERSONAL_DIR:
                continue
            if not entry.is_symlink() and not entry.is_dir():
                continue
            shared_path = entry.relative_to(shared_eng_root).as_posix()
            resolved = _resolve(entry)
            if (
                resolved is None
                or resolved == shared_eng_root
                or not resolved.is_relative_to(shared_eng_root)
                or not (resolved / "SKILL.md").is_file()
            ):
                result.refused.append(shared_path)
                log(
                    f"WARNING: not mounting shared-eng {shared_path}: not a skill "
                    "directory inside shared-eng"
                )
                continue
            if PERSONAL_DIR in resolved.relative_to(shared_eng_root).parts:
                continue
            kept = sources.setdefault(entry.name, resolved)
            if kept != resolved:
                log(
                    f"WARNING: shared-eng {shared_path} has the same name as "
                    f"{kept.relative_to(shared_eng_root).as_posix()}; mounting that one."
                )
    return sources


def _target_dirs(repo_root: Path, result: LinkResult, log: Logger) -> list[Path]:
    """Skill roots to write into. A root under a repo symlink is not written through."""
    dirs: list[Path] = []
    linked: list[Path] = []
    for rel in TARGET_ROOTS:
        prefixes = [
            repo_root.joinpath(*rel.parts[: i + 1]) for i in range(len(rel.parts))
        ]
        if any(p.is_symlink() for p in prefixes):
            linked.append(rel)
            continue
        try:
            (repo_root / rel).mkdir(parents=True, exist_ok=True)
        except OSError as err:
            result.skipped_roots.append(rel.as_posix())
            log(f"WARNING: not mounting into {rel.as_posix()}: {err}")
            continue
        dirs.append(repo_root / rel)
    for rel in linked:
        if _resolve(repo_root / rel) not in dirs:
            result.skipped_roots.append(rel.as_posix())
            log(f"note: not mounting into {rel.as_posix()}: it is under a repo symlink")
    return dirs


def link_review_skills(
    shared_eng_root: Path, repo_root: Path, *, log: Logger = _log_stderr
) -> LinkResult:
    """Mount shared-eng skills into the skill roots of `repo_root`.

    Raises `FileNotFoundError` when shared-eng has no skill sources or
    `repo_root` is missing, and `ValueError` when `repo_root` is inside
    `shared_eng_root`.
    """
    shared_eng_root = Path(shared_eng_root).resolve()
    repo_root = Path(repo_root).resolve()
    if not _source_dirs(shared_eng_root):
        raise FileNotFoundError(f"{shared_eng_root} has no plugins/*/skills or skills")
    if not repo_root.is_dir():
        raise FileNotFoundError(f"{repo_root} is not a directory")
    if repo_root.is_relative_to(shared_eng_root):
        raise ValueError(
            f"repo root {repo_root} is inside shared-eng root {shared_eng_root}"
        )

    result = LinkResult()
    sources = _collect_sources(shared_eng_root, result, log)
    for target_dir in _target_dirs(repo_root, result, log):
        for name in sorted(sources):
            link = target_dir / name
            repo_path = link.relative_to(repo_root).as_posix()
            if link.is_symlink() and os.readlink(link) == str(sources[name]):
                result.already_mounted.append(repo_path)
            elif link.is_symlink() or link.exists():
                result.kept.append(repo_path)
                log(
                    f"WARNING: keeping repo {repo_path}; shared-eng skill "
                    f"'{name}' is not mounted there."
                )
            else:
                link.symlink_to(sources[name], target_is_directory=True)
                result.mounted.append(repo_path)
    return result


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Mount shared-eng skills into a repo checkout for Faire Review.",
        allow_abbrev=False,
    )
    parser.add_argument("--shared-eng-root", required=True, type=Path)
    parser.add_argument("--repo-root", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        result = link_review_skills(args.shared_eng_root, args.repo_root)
    except FileNotFoundError as err:
        _log_stderr(f"ERROR: {err}")
        return 1
    except ValueError as err:
        _log_stderr(f"ERROR: {err}")
        return 2
    print(json.dumps(result.counts()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
