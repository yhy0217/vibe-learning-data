#!/usr/bin/env python3
"""
check_staleness.py — Git-aware staleness checker for markdown files with frontmatter references.

Usage:
    python3 check_staleness.py <base-directory>

Args:
    base-directory  Base directory containing markdown files to check recursively.

Behavior:
    - Finds all *.md files recursively in base-directory
    - Extracts 'references:' list from YAML frontmatter of each file
    - Skips URLs (https?://), self-references, and missing files
    - Checks staleness using a hybrid git/mtime strategy:
        * Git-based (preferred): compares commit history when both files are tracked
        * mtime fallback: uses os.stat().st_mtime when git info is unavailable
    - Prints per-file results and a summary

Exit codes:
    0  All files are up-to-date
    1  One or more stale references found
"""

from __future__ import annotations

import os
import re
import subprocess  # nosec B404
import sys
from datetime import datetime, timezone
from pathlib import Path

from _frontmatter_lib import extract_references

# ---------------------------------------------------------------------------
# Git helper functions
# ---------------------------------------------------------------------------


def is_git_repo(cwd: Path) -> bool:
    """Return True if cwd is inside a git repository."""
    result = subprocess.run(  # nosec B603 B607
        ["git", "rev-parse", "--git-dir"],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    return result.returncode == 0


def is_tracked(file: Path, cwd: Path) -> bool:
    """Return True if file is tracked by git."""
    result = subprocess.run(  # nosec B603 B607
        ["git", "ls-files", "--error-unmatch", str(file)],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    return result.returncode == 0


def has_uncommitted_changes(file: Path, cwd: Path) -> bool:
    """Return True if file has uncommitted changes (untracked, modified, or staged)."""
    file_str = str(file)

    # Check if untracked
    result = subprocess.run(  # nosec B603 B607
        ["git", "ls-files", "--others", "--exclude-standard"],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode == 0:
        untracked = result.stdout.splitlines()
        if any(
            line == file_str or (cwd / line).resolve() == file.resolve()
            for line in untracked
        ):
            return True

    # Check if modified (working tree)
    result = subprocess.run(  # nosec B603 B607
        ["git", "diff", "--quiet", file_str],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode != 0:
        return True

    # Check if staged
    result = subprocess.run(  # nosec B603 B607
        ["git", "diff", "--cached", "--quiet", file_str],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode != 0:
        return True

    return False


def get_last_commit_sha(file: Path, cwd: Path) -> str:
    """Return the last commit SHA that modified file, or '' if not found."""
    result = subprocess.run(  # nosec B603 B607
        ["git", "log", "-1", "--format=%H", "--", str(file)],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode == 0:
        return result.stdout.strip()
    return ""


def get_commit_timestamp(sha: str, cwd: Path) -> int:
    """Return the Unix epoch timestamp for a commit SHA, or 0 if not found."""
    if not sha:
        return 0
    result = subprocess.run(  # nosec B603 B607
        ["git", "show", "-s", "--format=%ct", sha],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode == 0:
        raw = result.stdout.strip()
        try:
            return int(raw)
        except ValueError:
            return 0
    return 0


def get_commit_date_human(sha: str, cwd: Path) -> str:
    """Return a human-readable commit date string (YYYY-MM-DD HH:MM:SS)."""
    if not sha:
        return "unknown"
    result = subprocess.run(  # nosec B603 B607
        ["git", "show", "-s", "--format=%ci", sha],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    if result.returncode == 0:
        raw = result.stdout.strip()
        # "%ci" format: "2024-01-15 10:30:00 +0000" — keep date + time portion
        parts = raw.split()
        if len(parts) >= 2:
            return f"{parts[0]} {parts[1]}"
        return raw
    return "unknown"


def is_ancestor(ancestor_sha: str, descendant_sha: str, cwd: Path) -> bool:
    """Return True if ancestor_sha is an ancestor of descendant_sha in git history."""
    result = subprocess.run(  # nosec B603 B607
        ["git", "merge-base", "--is-ancestor", ancestor_sha, descendant_sha],
        capture_output=True,
        text=True,
        cwd=cwd,
    )
    return result.returncode == 0


# ---------------------------------------------------------------------------
# URL utility
# ---------------------------------------------------------------------------


def is_url(ref: str) -> bool:
    """Return True if ref is an HTTP/HTTPS URL."""
    return bool(re.match(r"^https?://", ref))


# ---------------------------------------------------------------------------
# Internal: git-only comparison (both files must be committed)
# ---------------------------------------------------------------------------


def _is_stale_git(artifact: Path, ref: Path, base_dir: Path) -> tuple[bool | None, str]:
    """
    Compare two committed files using git history.

    Returns:
        (True, "git")   — stale
        (False, "git")  — up-to-date
        (None, "mtime") — fall back to mtime
    """
    artifact_sha = get_last_commit_sha(artifact, base_dir)
    ref_sha = get_last_commit_sha(ref, base_dir)

    if not artifact_sha or not ref_sha:
        return None, "mtime"

    if artifact_sha == ref_sha:
        return False, "git"

    # If artifact is ancestor of ref → ref was modified after artifact → stale
    if is_ancestor(artifact_sha, ref_sha, base_dir):
        return True, "git"

    # Could be on different branches — compare commit timestamps as tiebreaker
    artifact_ts = get_commit_timestamp(artifact_sha, base_dir)
    ref_ts = get_commit_timestamp(ref_sha, base_dir)

    if artifact_ts and ref_ts:
        return ref_ts > artifact_ts, "git"

    return False, "git"


# ---------------------------------------------------------------------------
# Public: hybrid staleness check
# ---------------------------------------------------------------------------


def check_staleness_hybrid(
    artifact: Path, ref: Path, base_dir: Path
) -> tuple[bool, str]:
    """
    Hybrid staleness check: git-aware with mtime fallback.

    Args:
        artifact:  The markdown file being checked (the "consumer" of the ref).
        ref:       The referenced file to compare against.
        base_dir:  Repository root / base directory used as cwd for git commands.

    Returns:
        (is_stale: bool, method: str)

    method values:
        "git"                  — both committed, pure git comparison
        "git-both-uncommitted" — both have uncommitted changes (false-positive suppressed)
        "git-uncommitted"      — only ref has uncommitted changes → stale
        "git-hybrid"           — artifact uncommitted, ref committed; mixed comparison
        "mtime"                — mtime-based comparison (fallback)
    """
    if is_git_repo(base_dir):
        if is_tracked(artifact, base_dir) and is_tracked(ref, base_dir):
            artifact_uncommitted = has_uncommitted_changes(artifact, base_dir)
            ref_uncommitted = has_uncommitted_changes(ref, base_dir)

            if ref_uncommitted and artifact_uncommitted:
                # Both files in active editing — suppress false positive
                return False, "git-both-uncommitted"

            if ref_uncommitted:
                # Reference being actively modified; artifact is committed → stale
                return True, "git-uncommitted"

            if artifact_uncommitted:
                # Artifact uncommitted; compare ref's last commit timestamp vs artifact mtime
                ref_sha = get_last_commit_sha(ref, base_dir)
                if ref_sha:
                    ref_ts = get_commit_timestamp(ref_sha, base_dir)
                    artifact_mtime = os.stat(artifact).st_mtime
                    if ref_ts and ref_ts > artifact_mtime:
                        return True, "git-hybrid"
                    return False, "git-hybrid"
                # Fall through to mtime

            else:
                # Both committed — pure git comparison
                stale, method = _is_stale_git(artifact, ref, base_dir)
                if stale is not None:
                    return stale, method
                # Fall through to mtime

    # mtime fallback
    artifact_mtime = os.stat(artifact).st_mtime
    ref_mtime = os.stat(ref).st_mtime
    return ref_mtime > artifact_mtime, "mtime"


# ---------------------------------------------------------------------------
# Per-file check (internal)
# ---------------------------------------------------------------------------


def _mtime_human(path: Path) -> str:
    """Return a human-readable mtime string for a file (UTC)."""
    ts = os.stat(path).st_mtime
    return datetime.fromtimestamp(ts, tz=timezone.utc).strftime("%Y-%m-%d %H:%M:%S")


def _check_single_file(md_file: Path, base_dir: Path) -> tuple[bool, list[str]]:
    """
    Check one markdown file for stale references.

    Returns:
        (has_stale: bool, lines: list[str])
    """
    lines: list[str] = []
    rel = md_file.relative_to(base_dir)
    mtime_str = _mtime_human(md_file)

    lines.append(f"Staleness Check for: {rel}")
    lines.append(f"File modified: {mtime_str}")
    lines.append("")

    refs = extract_references(md_file)
    if not refs:
        lines.append("  (no references found)")
        return False, lines

    stale: list[tuple[str, str, str]] = []  # (ref, method, detail)
    up_to_date: list[tuple[str, str, str]] = []  # (ref, method, detail)
    url_refs: list[str] = []
    self_refs: list[str] = []
    missing_refs: list[str] = []

    for ref in refs:
        if not ref:
            continue

        if is_url(ref):
            url_refs.append(ref)
            continue

        # Resolve path relative to base_dir
        if ref.startswith("/"):
            ref_path = Path(ref)
        else:
            ref_path = (base_dir / ref).resolve()

        if not ref_path.is_file():
            missing_refs.append(ref)
            continue

        # Self-reference check
        try:
            if ref_path.resolve() == md_file.resolve():
                self_refs.append(ref)
                continue
        except OSError:
            pass

        # Staleness check
        is_stale, method = check_staleness_hybrid(md_file, ref_path, base_dir)

        if is_stale:
            if method == "git-uncommitted":
                detail = "uncommitted changes (actively being modified)"
            elif method in ("git", "git-hybrid"):
                artifact_sha = get_last_commit_sha(md_file, base_dir)
                ref_sha = get_last_commit_sha(ref_path, base_dir)
                artifact_date = (
                    get_commit_date_human(artifact_sha, base_dir)
                    if artifact_sha
                    else "unknown"
                )
                ref_date = (
                    get_commit_date_human(ref_sha, base_dir) if ref_sha else "unknown"
                )
                detail = (
                    f"[git] Reference: {ref_sha[:7] if ref_sha else '?'}@{ref_date}  "
                    f"Artifact: {artifact_sha[:7] if artifact_sha else '?'}@{artifact_date}"
                )
            else:
                detail = f"Modified: {_mtime_human(ref_path)}"
            stale.append((ref, method, detail))
        else:
            if method == "git-both-uncommitted":
                detail = (
                    "[git] Both files have uncommitted changes (active editing session)"
                )
            elif method in ("git", "git-hybrid"):
                ref_sha = get_last_commit_sha(ref_path, base_dir)
                ref_date = (
                    get_commit_date_human(ref_sha, base_dir) if ref_sha else "unknown"
                )
                detail = f"[git] {ref_sha[:7] if ref_sha else '?'}@{ref_date}"
            else:
                detail = f"Modified: {_mtime_human(ref_path)}"
            up_to_date.append((ref, method, detail))

    # Render report section for this file

    if stale:
        lines.append(f"[!] Stale references found ({len(stale)}):")
        lines.append("    The following files were modified AFTER this file:")
        lines.append("")
        for ref, _method, detail in stale:
            lines.append(f"  x {ref}")
            lines.append(f"    {detail}")
        lines.append("")

    if up_to_date:
        lines.append(f"[ok] Up-to-date references ({len(up_to_date)}):")
        for ref, _method, detail in up_to_date:
            lines.append(f"  v {ref}")
            lines.append(f"    {detail}")
        lines.append("")

    if url_refs:
        lines.append(
            f"[url] External URL references ({len(url_refs)}) - not checked for staleness:"
        )
        for ref in url_refs:
            lines.append(f"  -> {ref}")
        lines.append("")

    if self_refs:
        lines.append(f"[warn] Self-references detected ({len(self_refs)}):")
        lines.append("    This file references itself. This is likely an error.")
        for ref in self_refs:
            lines.append(f"  ! {ref}")
        lines.append("")

    if missing_refs:
        lines.append(f"[warn] Missing references ({len(missing_refs)}):")
        for ref in missing_refs:
            lines.append(f"  ? {ref} (file not found)")
        lines.append("")

    if stale:
        lines.append("Result: File may be STALE")
        lines.append(
            "    Referenced files have been updated since this file was last modified."
        )
        lines.append("    Consider reviewing and updating this artifact.")
    else:
        lines.append("Result: File is UP-TO-DATE")
        lines.append(
            "    All local file references are older than or equal to this file."
        )
    lines.append("")

    return bool(stale), lines


# ---------------------------------------------------------------------------
# Public: check_all
# ---------------------------------------------------------------------------


def check_all(base_dir: Path) -> tuple[bool, str]:
    """
    Check all markdown files for staleness.

    Args:
        base_dir:  Root directory to search recursively for *.md files.

    Returns:
        (has_stale: bool, report: str)
    """
    base_dir = base_dir.resolve()

    report_lines: list[str] = []
    report_lines.append("=== Checking all markdown files for staleness ===")
    report_lines.append(f"Base directory: {base_dir}")

    if is_git_repo(base_dir):
        report_lines.append(
            "[ok] Git repository detected - using commit-based staleness checking"
        )
    else:
        report_lines.append(
            "[warn] Not a git repository - using file modification time checking"
        )
    report_lines.append("")

    md_files = sorted(base_dir.rglob("*.md"))

    if not md_files:
        report_lines.append(f"No markdown files found in {base_dir}")
        return False, "\n".join(report_lines)

    report_lines.append(f"Found {len(md_files)} markdown file(s)")
    report_lines.append("")

    stale_files: list[Path] = []

    for md_file in md_files:
        has_stale, file_lines = _check_single_file(md_file, base_dir)
        report_lines.extend(file_lines)
        report_lines.append("---")
        report_lines.append("")
        if has_stale:
            stale_files.append(md_file)

    # Summary
    report_lines.append("=== Summary ===")
    report_lines.append(f"Total files checked: {len(md_files)}")
    report_lines.append(f"Stale files: {len(stale_files)}")
    report_lines.append("")

    if stale_files:
        report_lines.append("Stale files found:")
        for f in stale_files:
            report_lines.append(f"  x {f.relative_to(base_dir)}")
        report_lines.append("")
    else:
        report_lines.append("All files are up-to-date!")

    return bool(stale_files), "\n".join(report_lines)


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------


def main() -> None:
    if len(sys.argv) != 2:
        print(
            "Usage: check_staleness.py <base-directory>\n"
            "\n"
            "Arguments:\n"
            "  base-directory  Base directory containing markdown files to check\n"
            "\n"
            "Exit codes:\n"
            "  0  All up-to-date\n"
            "  1  One or more stale references found",
            file=sys.stderr,
        )
        sys.exit(1)

    base_dir = Path(sys.argv[1])

    if not base_dir.is_dir():
        print(f"Error: Directory not found: {base_dir}", file=sys.stderr)
        sys.exit(1)

    has_stale, report = check_all(base_dir)
    print(report)
    sys.exit(1 if has_stale else 0)


if __name__ == "__main__":
    main()
