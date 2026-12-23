"""Shared utilities for skill verification."""

import re
from pathlib import Path
from typing import Any, Dict, Optional, Tuple

import yaml


def parse_skill_md(
    skill_path: Path,
) -> Tuple[Optional[Dict[str, Any]], Optional[str], Optional[str]]:
    """
    Parse SKILL.md into frontmatter and body.

    Args:
        skill_path: Path to the skill directory containing SKILL.md

    Returns:
        Tuple of (frontmatter_dict, body_text, error_message)
        - On success: (frontmatter, body, None)
        - On failure: (None, None, error_message)
    """
    skill_md = skill_path / "SKILL.md"

    if not skill_md.exists():
        return None, None, "SKILL.md not found"

    content = skill_md.read_text()

    # Parse YAML frontmatter (between --- markers)
    frontmatter_match = re.match(r"^---\s*\n(.*?)\n---\s*\n(.*)$", content, re.DOTALL)

    if not frontmatter_match:
        return None, None, "Could not parse frontmatter"

    try:
        frontmatter = yaml.safe_load(frontmatter_match.group(1)) or {}
        body = frontmatter_match.group(2).strip()
        return frontmatter, body, None
    except yaml.YAMLError as e:
        return None, None, f"Invalid YAML frontmatter: {e}"
