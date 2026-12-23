#!/usr/bin/env python3
"""
restore_trusted_skills.py — Strip PR-controlled skill dirs; keep trusted mounts.

Faire Review checks out the PR head so reviewers can read the changed code, then
discovers and executes agent skills from that same tree (`.agents/skills`,
`.claude/skills`, `.cursor/skills`, including nested copies). Cursor also
auto-discovers those directories from cwd. A PR that adds `always_review: true`,
rewrites a skill body/script, or replaces a skills symlink would be loaded and
followed by the reviewer (CREV-279).

Production does not keep the trusted skill set as git blobs at those paths.
After checkout, `link_skills` / `link_skills_into` plants untracked symlinks
from a pinned shared-eng clone into `.agents/skills` (and skips names the
target already has). Those mounts are not on `base_sha`.

This script runs after diffs have already been captured. It:

  0. With `--snapshot-dir`, copies the PR-head version of each changed file
     under a skill root to `<snapshot-dir>/<repo path>.head` before anything
     is reset (see "PR-head snapshot" below).
  1. Removes skill-parent symlinks (e.g. a `.agents` link planted outside
     the repo) — the linker never creates those.
  2. Inside each skill root, removes every entry that is not an untracked
     symlink, so PR-added or PR-shadowed real directories go away while
     runtime linker mounts stay.
  3. Restores skill roots that exist on `base_sha` via per-entry
     `git checkout <base_sha> -- <root>/<child>` (repo-vendored skills).
     Untracked mounts are left in place. Checkout of a root or child that
     is an untracked symlink is skipped so a mount is not overwritten.

Missing / unreadable `base_sha` is fatal. Falling back to head would reintroduce
the vulnerability. If the base commit is not local it is fetched from origin,
matching `filter_generated_files`. An unreachable base fails the job.

PR-head snapshot
----------------
After the reset a PR-edited skill file is on disk at its base version, so a
grader reading the working tree cannot see the lines a finding cites. The
snapshot keeps the head version readable as inert data:
  - The directory must resolve under the repo's `.stored_answers/`, which the
    reset walk and skill discovery never enter, and every copy ends in
    `.head`, so no loader recognizes it as a skill file.
  - Content comes from git blobs at `head_sha`, never the working tree.
    Symlinks, submodules, binary files and files over the size caps are
    skipped, not copied.
  - A snapshot failure is logged, the snapshot directory is removed so
    consumers fall back to the working tree, and the reset still runs.

Usage:
    python3 restore_trusted_skills.py --repo-dir <path> --summary <pr_summary.json> \
        [--snapshot-dir <repo>/.stored_answers/.../guidance-head]

Stdout JSON:
    {"restored_count": N, "removed_count": K, "base_sha": "<sha>"}
    plus "snapshot_count": S with `--snapshot-dir`.

Exit codes:
    0 — Success (including "base has no skill roots" — git-tracked PR skills
        are gone; untracked linker mounts remain).
    1 — Fatal: missing summary/base_sha, git failure, or I/O error.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import shutil
import subprocess  # nosec B404
import sys
from pathlib import Path

logger = logging.getLogger(__name__)

SKILL_PARENT_NAMES = frozenset({".agents", ".claude", ".cursor"})
# os.walk of a consumer monorepo is otherwise dominated by these trees, and
# Cursor does not load skills from them. An attacker hiding a skill here is
# outside the auto-discovery surface this script is closing.
_WALK_PRUNE_NAMES = frozenset(
    {
        ".git",
        "node_modules",
        ".venv",
        "vendor",
        "__pycache__",
        ".tox",
        ".mypy_cache",
        ".stored_answers",
    }
)

SNAPSHOT_SUFFIX = ".head"
SNAPSHOT_REQUIRED_ANCESTOR = ".stored_answers"
MAX_SNAPSHOT_FILE_BYTES = 2 * 1024 * 1024
MAX_SNAPSHOT_TOTAL_BYTES = 16 * 1024 * 1024
_BINARY_SNIFF_BYTES = 8192
_GIT_REGULAR_FILE_MODES = frozenset({"100644", "100755"})


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(argv: list[str], *, check: bool = True) -> subprocess.CompletedProcess[str]:
    return subprocess.run(  # nosec B603 B607
        argv, check=check, text=True, capture_output=True
    )


def _read_base_sha(summary_path: Path) -> str:
    """Return the non-empty `base_sha` from `pr_summary.json`, or raise."""
    data = json.loads(summary_path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ValueError(f"pr_summary.json root is not an object: {summary_path}")
    base_sha = data.get("base_sha")
    if not isinstance(base_sha, str) or not base_sha.strip():
        raise ValueError(f"pr_summary.json is missing base_sha: {summary_path}")
    return base_sha.strip()


def _ensure_source_present(repo_dir: Path, source: str) -> None:
    """Fetch `source` when its commit object is not available locally."""
    present = _run(
        ["git", "-C", str(repo_dir), "cat-file", "-e", f"{source}^{{commit}}"],
        check=False,
    )
    if present.returncode == 0:
        return
    _run(["git", "-C", str(repo_dir), "fetch", "--quiet", "origin", source])


def _skill_root_of(posix_path: str) -> str | None:
    """Return the skill-root prefix of a repo-relative POSIX path, if any."""
    parts = posix_path.split("/")
    for i in range(1, len(parts)):
        if parts[i] == "skills" and parts[i - 1] in SKILL_PARENT_NAMES:
            return "/".join(parts[: i + 1])
    return None


def _is_safe_repo_relative(repo_dir: Path, rel: str) -> bool:
    if not rel or rel.startswith("/") or any(part == ".." for part in rel.split("/")):
        return False
    resolved = (repo_dir / rel).resolve()
    try:
        resolved.relative_to(repo_dir.resolve())
    except ValueError:
        return False
    return True


def _is_untracked_symlink(repo_dir: Path, path: Path) -> bool:
    """True when `path` is a symlink git does not track (runtime skill mount)."""
    if not path.is_symlink():
        return False
    try:
        rel = path.relative_to(repo_dir).as_posix()
    except ValueError:
        return False
    listed = _run(["git", "-C", str(repo_dir), "ls-files", "--", rel])
    return not listed.stdout.strip()


def iter_base_skill_roots(repo_dir: Path, source: str) -> list[str]:
    """Skill-root paths present on `source`, lexically sorted and de-duplicated."""
    listed = _run(["git", "-C", str(repo_dir), "ls-tree", "-r", "--name-only", source])
    roots: set[str] = set()
    for raw in listed.stdout.splitlines():
        rel = raw.strip().replace("\\", "/")
        if not rel:
            continue
        root = _skill_root_of(rel)
        if root is None:
            continue
        if not _is_safe_repo_relative(repo_dir, root):
            logger.warning("Skipping unsafe base skill root %r", root)
            continue
        roots.add(root)
    return sorted(roots)


def iter_working_tree_skill_paths(repo_dir: Path) -> list[Path]:
    """Working-tree skill roots and skill-parent symlinks under `repo_dir`."""
    repo = repo_dir.resolve()
    found: set[Path] = set()
    for dirpath, dirnames, _filenames in os.walk(repo, followlinks=False):
        dirnames[:] = [name for name in dirnames if name not in _WALK_PRUNE_NAMES]
        parent = Path(dirpath)
        for name in list(dirnames):
            child = parent / name
            if name in SKILL_PARENT_NAMES and child.is_symlink():
                found.add(child)
                dirnames.remove(name)
                continue
            if name == "skills" and parent.name in SKILL_PARENT_NAMES:
                found.add(child)
                dirnames.remove(name)
    return sorted(found)


def _remove_path(path: Path) -> None:
    if path.is_symlink() or path.is_file():
        path.unlink()
        return
    if path.is_dir():
        shutil.rmtree(path)


def _strip_untrusted_skill_paths(repo: Path, working_paths: list[Path]) -> int:
    """Remove PR-controlled skill paths; keep untracked runtime mounts.

    Returns the number of untrusted paths removed.
    """
    removed = 0
    parent_symlinks = [
        path
        for path in working_paths
        if path.name in SKILL_PARENT_NAMES and path.is_symlink()
    ]
    skill_roots = [path for path in working_paths if path not in parent_symlinks]

    for path in parent_symlinks:
        logger.info("Removing untrusted skill-parent symlink %s", path)
        _remove_path(path)
        removed += 1

    for path in skill_roots:
        if _is_untracked_symlink(repo, path):
            logger.info("Keeping runtime skill mount %s", path)
            continue
        if path.is_symlink() or path.is_file():
            logger.info("Removing untrusted skill path %s", path)
            _remove_path(path)
            removed += 1
            continue
        if not path.is_dir():
            continue
        for child in list(path.iterdir()):
            if _is_untracked_symlink(repo, child):
                logger.info("Keeping runtime skill mount %s", child)
                continue
            logger.info("Removing untrusted skill path %s", child)
            _remove_path(child)
            removed += 1
        if path.is_dir() and not any(path.iterdir()):
            _remove_path(path)

    return removed


def _base_tree_children(repo_dir: Path, source: str, root: str) -> list[str] | None:
    """Child names of `root` on `source`, or None if `root` is not a tree."""
    listed = _run(
        ["git", "-C", str(repo_dir), "ls-tree", "--name-only", f"{source}:{root}"],
        check=False,
    )
    if listed.returncode != 0:
        return None
    return [line.strip() for line in listed.stdout.splitlines() if line.strip()]


def _checkout_paths_for_root(repo: Path, source: str, root: str) -> list[str]:
    """Paths under `root` to restore from `source`, skipping runtime mounts."""
    children = _base_tree_children(repo, source, root)
    if children is None:
        return [root]
    paths: list[str] = []
    for name in children:
        child_rel = f"{root}/{name}"
        if _is_untracked_symlink(repo, repo / child_rel):
            logger.info(
                "Skipping checkout of %s; runtime mount occupies the name", child_rel
            )
            continue
        paths.append(child_rel)
    return paths


def restore(repo_dir: Path, base_sha: str) -> tuple[int, int]:
    """Strip PR-controlled skill dirs; restore vendored ones from `base_sha`.

    Untracked skill symlinks planted by the runner's skill linker are kept.
    Returns `(restored_count, removed_count)`.
    """
    repo = repo_dir.resolve()
    _ensure_source_present(repo, base_sha)
    working_paths = iter_working_tree_skill_paths(repo)
    removed_count = _strip_untrusted_skill_paths(repo, working_paths)

    base_roots = iter_base_skill_roots(repo, base_sha)
    checkout_paths: list[str] = []
    restored_count = 0
    for root in base_roots:
        if _is_untracked_symlink(repo, repo / root):
            logger.info("Keeping runtime skill mount %s", repo / root)
            continue
        paths = _checkout_paths_for_root(repo, base_sha, root)
        if not paths:
            continue
        checkout_paths.extend(paths)
        restored_count += 1
    if checkout_paths:
        _run(
            [
                "git",
                "-C",
                str(repo),
                "checkout",
                "--quiet",
                base_sha,
                "--",
                *checkout_paths,
            ]
        )
        logger.info(
            "Restored %d skill root(s) from base %s",
            restored_count,
            base_sha,
        )
    else:
        logger.info(
            "Base %s has no skill roots to check out; runtime mounts left in place",
            base_sha,
        )

    return restored_count, removed_count


def _read_head_sha(summary_path: Path) -> str:
    """Return `head_sha` from `pr_summary.json`, or `HEAD` when it is absent."""
    data = json.loads(summary_path.read_text(encoding="utf-8"))
    head_sha = data.get("head_sha") if isinstance(data, dict) else None
    if not isinstance(head_sha, str) or not head_sha.strip():
        return "HEAD"
    head_sha = head_sha.strip()
    if head_sha.startswith("-"):
        raise ValueError(f"pr_summary.json head_sha is not a revision: {head_sha!r}")
    return head_sha


def _is_safe_snapshot_rel(rel: str) -> bool:
    parts = rel.split("/")
    return (
        "\0" not in rel
        and not rel.startswith("/")
        and all(part not in ("", ".", "..") for part in parts)
        and SNAPSHOT_REQUIRED_ANCESTOR not in parts
    )


def _changed_skill_paths(repo: Path, base_sha: str, head_sha: str) -> list[str]:
    """Skill-root paths that `base...head` adds or modifies."""
    argv = [
        "git",
        "-C",
        str(repo),
        "-c",
        "core.quotePath=false",
        "diff",
        "-z",
        "--no-ext-diff",
        "--name-only",
        "--no-renames",
        "--diff-filter=d",
    ]
    listed = _run([*argv, f"{base_sha}...{head_sha}"], check=False)
    if listed.returncode != 0:
        listed = _run([*argv, f"{base_sha}..{head_sha}"])
    return [
        rel
        for rel in listed.stdout.split("\0")
        if rel and _skill_root_of(rel) is not None
    ]


def _ls_tree_entry(repo: Path, rev: str, rel: str) -> tuple[str, str, int] | None:
    """`(mode, oid, size)` of `rel` at `rev`, or None when it is absent."""
    listed = _run(
        ["git", "--literal-pathspecs", "-C", str(repo), "ls-tree", "-z", "-l"]
        + [rev, "--", rel]
    )
    for record in listed.stdout.split("\0"):
        meta, _, name = record.partition("\t")
        fields = meta.split()
        if name == rel and len(fields) == 4:
            mode, _, oid, size = fields
            return mode, oid, int(size) if size.isdigit() else 0
    return None


def _read_blob(repo: Path, oid: str) -> bytes:
    return subprocess.run(  # nosec B603 B607
        ["git", "-C", str(repo), "cat-file", "blob", oid],
        check=True,
        capture_output=True,
    ).stdout


def _snapshot_dir_path(repo: Path, snapshot_dir: Path) -> Path:
    return snapshot_dir if snapshot_dir.is_absolute() else repo / snapshot_dir


def _is_safe_snapshot_dir(repo_resolved: Path, resolved: Path) -> bool:
    return resolved.is_relative_to(repo_resolved) and (
        SNAPSHOT_REQUIRED_ANCESTOR in resolved.relative_to(repo_resolved).parts[:-1]
    )


def _prepare_snapshot_dir(repo: Path, snapshot_dir: Path) -> Path:
    """Empty `snapshot_dir` and return it resolved; refuse unsafe locations."""
    path = _snapshot_dir_path(repo, snapshot_dir)

    def _check(resolved: Path) -> None:
        if not _is_safe_snapshot_dir(repo, resolved):
            raise ValueError(
                f"Snapshot dir must resolve under the repo's "
                f"{SNAPSHOT_REQUIRED_ANCESTOR}/: {resolved}"
            )

    if path.is_symlink():
        path.unlink()
    _check(path.resolve())
    if path.exists():
        shutil.rmtree(path)
    path.mkdir(parents=True)
    resolved = path.resolve()
    _check(resolved)
    return resolved


def _write_snapshot_file(root: Path, rel: str, data: bytes) -> None:
    """Write `data` to `<root>/<rel>.head` without following any symlink."""
    dest = root / (rel + SNAPSHOT_SUFFIX)
    dest.parent.mkdir(parents=True, exist_ok=True)
    if not dest.parent.resolve().is_relative_to(root):
        raise ValueError(f"Snapshot path escapes {root}: {rel}")
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
    with os.fdopen(os.open(dest, flags, 0o644), "wb") as handle:
        handle.write(data)


def _snapshot_one(
    repo: Path, root: Path, head_sha: str, rel: str, total_bytes: int
) -> int | None:
    """Copy one head blob; return its size, or None when it is skipped."""
    entry = _ls_tree_entry(repo, head_sha, rel) if _is_safe_snapshot_rel(rel) else None
    if entry is None:
        reason = "unsafe path or missing on head"
    elif entry[0] not in _GIT_REGULAR_FILE_MODES:
        reason = f"git mode {entry[0]} (symlink or submodule)"
    elif entry[2] > MAX_SNAPSHOT_FILE_BYTES:
        reason = "over the per-file cap"
    elif total_bytes + entry[2] > MAX_SNAPSHOT_TOTAL_BYTES:
        reason = "over the total cap"
    else:
        data = _read_blob(repo, entry[1])
        if b"\0" in data[:_BINARY_SNIFF_BYTES]:
            reason = "binary"
        else:
            try:
                _write_snapshot_file(root, rel, data)
                return len(data)
            except (OSError, ValueError) as e:
                reason = f"write failed ({e})"
    logger.info("Not snapshotting %s: %s", rel, reason)
    return None


def snapshot_skill_heads(
    repo_dir: Path, base_sha: str, head_sha: str, snapshot_dir: Path
) -> int:
    """Copy PR-head skill-root files to `snapshot_dir`; return how many.

    Must run before `restore`, which resets skill roots to `base_sha`.
    """
    repo = repo_dir.resolve()
    _ensure_source_present(repo, base_sha)
    root = _prepare_snapshot_dir(repo, snapshot_dir)
    copied = total_bytes = 0
    for rel in _changed_skill_paths(repo, base_sha, head_sha):
        written = _snapshot_one(repo, root, head_sha, rel, total_bytes)
        if written is not None:
            copied += 1
            total_bytes += written
    logger.info("Snapshotted %d PR-head skill file(s) to %s", copied, root)
    return copied


def _discard_snapshot(repo_dir: Path, snapshot_dir: Path) -> None:
    repo = repo_dir.resolve()
    path = _snapshot_dir_path(repo, snapshot_dir)
    try:
        if path.is_symlink():
            path.unlink()
        elif path.is_dir() and _is_safe_snapshot_dir(repo, path.resolve()):
            shutil.rmtree(path)
    except OSError:
        logger.warning("Could not remove snapshot dir %s", path, exc_info=True)


def _try_snapshot_skill_heads(
    repo_dir: Path, summary_path: Path, base_sha: str, snapshot_dir: Path
) -> int:
    """Best-effort `snapshot_skill_heads`; a failure never blocks the reset."""
    try:
        head_sha = _read_head_sha(summary_path)
        return snapshot_skill_heads(repo_dir, base_sha, head_sha, snapshot_dir)
    except (OSError, ValueError, subprocess.CalledProcessError):
        logger.warning(
            "PR-head snapshot failed; consumers fall back to the working tree",
            exc_info=True,
        )
    _discard_snapshot(repo_dir, snapshot_dir)
    return 0


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo-dir", required=True, type=Path)
    parser.add_argument(
        "--summary",
        required=True,
        type=Path,
        help="pr_summary.json; its `base_sha` is the only trusted skill source.",
    )
    parser.add_argument(
        "--snapshot-dir",
        type=Path,
        default=None,
        help=(
            "Directory under .stored_answers/ that receives `<path>.head` "
            "copies of changed PR-head skill files before the reset."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    repo_dir: Path = args.repo_dir
    summary_path: Path = args.summary

    if not repo_dir.is_dir():
        logger.error("Repo dir is not a directory: %s", repo_dir)
        return 1
    if not summary_path.is_file():
        logger.error("Summary path is not a file: %s", summary_path)
        return 1

    try:
        base_sha = _read_base_sha(summary_path)
        snapshot_count = None
        if args.snapshot_dir is not None:
            snapshot_count = _try_snapshot_skill_heads(
                repo_dir, summary_path, base_sha, args.snapshot_dir
            )
        restored_count, removed_count = restore(repo_dir, base_sha)
    except subprocess.CalledProcessError as e:
        logger.error(
            "git failed while restoring trusted skills: %s\nstderr: %s",
            " ".join(e.cmd) if isinstance(e.cmd, list) else str(e.cmd),
            (e.stderr or "").strip(),
        )
        return 1
    except (OSError, ValueError, json.JSONDecodeError):
        logger.exception("Fatal error while restoring trusted skills")
        return 1

    payload: dict[str, object] = {
        "restored_count": restored_count,
        "removed_count": removed_count,
        "base_sha": base_sha,
    }
    if snapshot_count is not None:
        payload["snapshot_count"] = snapshot_count
    print(json.dumps(payload))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
