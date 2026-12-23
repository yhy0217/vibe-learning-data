"""
_frontmatter_lib.py — Shared utilities for parsing YAML frontmatter.

Shared by validate_references.py and check_staleness.py.
"""

from pathlib import Path


def extract_references(file: Path) -> list[str]:
    """
    Extract references list from YAML frontmatter.

    Returns list of reference strings from the 'references:' key.
    Returns empty list if no frontmatter or no references key.
    """
    refs: list[str] = []
    in_frontmatter = False
    in_references = False

    try:
        lines = file.read_text(encoding="utf-8").splitlines()
    except OSError:
        return refs

    for line in lines:
        if line.strip() == "---":
            if not in_frontmatter:
                in_frontmatter = True
                continue
            else:
                break

        if not in_frontmatter:
            continue

        if line.startswith("references:"):
            in_references = True
            continue

        if in_references:
            stripped = line.strip()
            if stripped.startswith("- "):
                refs.append(stripped[2:].strip())
            elif line and line[0].isalpha():
                # New top-level key — exit references block
                in_references = False

    return refs
