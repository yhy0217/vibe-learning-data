#!/usr/bin/env python3
"""
validate_references.py — Check frontmatter references and internal links.

Usage:
    python3 validate_references.py <spec_dir>

Exit codes:
    0 = All checks passed
    1 = Major issues found
    2 = Critical issues found
"""

import re
import sys
from pathlib import Path

from _frontmatter_lib import extract_references

_ANCHOR_PUNCTUATION_RE = re.compile(r"[^\w\s-]")
_ANCHOR_WHITESPACE_RE = re.compile(r"\s+")
_HEADING_RE = re.compile(r"^#{1,6}\s+(.*)$")
_LINK_RE = re.compile(r"\[([^\]]+)\]\(([^)]+)\)")
_URL_RE = re.compile(r"^https?://")


def _normalize_anchor(value: str) -> str:
    """Normalize markdown heading text into a GitHub-style anchor."""
    value = value.strip().lower()
    value = value.rstrip("#").strip()
    value = _ANCHOR_PUNCTUATION_RE.sub("", value)
    return _ANCHOR_WHITESPACE_RE.sub("-", value).strip("-")


def _extract_heading_anchors(content: str) -> set[str]:
    """Extract normalized heading anchors, including duplicate suffixes."""
    anchors: set[str] = set()
    duplicate_counts: dict[str, int] = {}

    for line in content.splitlines():
        match = _HEADING_RE.match(line)
        if not match:
            continue

        base_anchor = _normalize_anchor(match.group(1))
        if not base_anchor:
            continue

        duplicate_index = duplicate_counts.get(base_anchor, 0)
        anchor = (
            base_anchor if duplicate_index == 0 else f"{base_anchor}-{duplicate_index}"
        )
        duplicate_counts[base_anchor] = duplicate_index + 1
        anchors.add(anchor)

    return anchors


def _read_text(file: Path) -> str | None:
    """Read markdown file contents."""
    try:
        return file.read_text(encoding="utf-8")
    except OSError:
        return None


def _get_heading_anchors(file: Path) -> set[str]:
    """Return normalized heading anchors for a markdown file."""
    content = _read_text(file)
    if content is None:
        return set()
    return _extract_heading_anchors(content)


def _resolve_spec_path(spec_dir: Path, target: str) -> Path:
    """Resolve a markdown path relative to the spec directory."""
    return Path(target) if target.startswith("/") else spec_dir / target


def _split_markdown_target(target: str) -> tuple[str | None, str | None]:
    """Split a markdown target into file and anchor components."""
    if target.startswith("#"):
        return None, _normalize_anchor(target[1:])

    file_target, separator, anchor = target.partition("#")
    return file_target, _normalize_anchor(anchor) if separator else None


def validate(spec_dir: Path) -> tuple[list[str], list[str], list[str]]:
    """
    Validate references and internal links across all *.md files in spec_dir.

    Returns (critical, major, minor) issue lists.
    """
    critical: list[str] = []
    major: list[str] = []
    minor: list[str] = []

    for md_file in sorted(spec_dir.glob("*.md")):
        if not md_file.is_file():
            continue

        filename = md_file.name
        content = _read_text(md_file)
        if content is None:
            continue

        for ref in extract_references(md_file):
            if not ref or _URL_RE.match(ref):
                continue

            if not _resolve_spec_path(spec_dir, ref).is_file():
                critical.append(
                    f"CRITICAL: {filename} references non-existent file: {ref}"
                )

        for _text, target in _LINK_RE.findall(content):
            if not target:
                continue

            file_target, anchor = _split_markdown_target(target)

            if file_target is None:
                if anchor and anchor not in _get_heading_anchors(md_file):
                    major.append(f"MAJOR: {filename} has broken section link: {target}")
                continue

            if not file_target.endswith(".md"):
                continue

            link_path = _resolve_spec_path(spec_dir, file_target)
            if not link_path.is_file():
                major.append(f"MAJOR: {filename} has broken file link: {target}")
                continue

            if anchor and anchor not in _get_heading_anchors(link_path):
                # file.md#section needs both the file and the anchor to exist
                major.append(f"MAJOR: {filename} has broken file link: {target}")

    return critical, major, minor


def main() -> None:
    if len(sys.argv) < 2:
        print("Usage: validate_references.py <spec_dir>", file=sys.stderr)
        sys.exit(2)

    spec_dir = Path(sys.argv[1])

    critical, major, minor = validate(spec_dir)

    for issue in critical:
        print(issue)
    for issue in major:
        print(issue)
    for issue in minor:
        print(issue)

    if critical:
        sys.exit(2)
    elif major:
        sys.exit(1)
    else:
        sys.exit(0)


if __name__ == "__main__":
    main()
