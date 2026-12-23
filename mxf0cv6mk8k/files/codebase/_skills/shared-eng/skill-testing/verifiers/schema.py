"""
Schema Verifier

Validates SKILL.md format against the Agent Skills specification and
confirms the skill can be converted to XML for agent prompts.

Uses the skills_ref Python API (validate, to_prompt) from the
official skills-ref library.

Specification: https://agentskills.io/specification
"""

import re
import sys
from pathlib import Path
from typing import List, Optional, Tuple

from skills_ref import to_prompt as skills_to_prompt
from skills_ref import validate as skills_validate

from ._common import LintError

_REPO_ROOT = Path(__file__).resolve().parent.parent.parent
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))

from verifier_common.frontmatter_allowlist import (  # noqa: E402
    SKILLS_REF_KNOWN_EXTRA_FIELDS,
)

_KNOWN_FIELDS = SKILLS_REF_KNOWN_EXTRA_FIELDS

_UNEXPECTED_FIELDS_RE = re.compile(
    r"^Unexpected fields? in frontmatter: (.+)\. Only \[.+\] are allowed\.$"
)


def _is_known_field_error(error_str: str) -> bool:
    """Return True if the error is only about fields in _KNOWN_FIELDS."""
    m = _UNEXPECTED_FIELDS_RE.match(error_str)
    if not m:
        return False
    fields = {f.strip() for f in m.group(1).split(",")}
    return fields.issubset(_KNOWN_FIELDS)


def _skill_md_path(skill_path: Path) -> Path:
    """Path to SKILL.md for reporting (so Trunk opens the right file)."""
    return skill_path / "SKILL.md" if skill_path.is_dir() else skill_path


def verify_errors(skill_path: Path) -> List[LintError]:
    """
    Verify skill schema and XML generation; return one LintError per failure.
    For use by Trunk or other tooling that needs machine-readable output.
    """
    path = _skill_md_path(skill_path)

    if skills_validate is None or skills_to_prompt is None:
        return [
            LintError(
                path,
                1,
                0,
                "skills-ref not installed. Install with: pip install skills-ref",
                code="schema",
                severity="error",
            )
        ]

    # Step 1: Validate schema
    try:
        errors = skills_validate(skill_path)
        if errors:
            if isinstance(errors, list):
                errors = [e for e in errors if not _is_known_field_error(str(e))]
            elif _is_known_field_error(str(errors)):
                errors = None
        if errors:
            if isinstance(errors, list):
                return [
                    LintError(
                        path,
                        getattr(e, "line", 1),
                        getattr(e, "column", 0),
                        str(e),
                        code="schema",
                        severity="error",
                    )
                    for e in errors
                ]
            return [
                LintError(
                    path,
                    1,
                    0,
                    str(errors),
                    code="schema",
                    severity="error",
                )
            ]
    except Exception as e:
        return [
            LintError(
                path,
                1,
                0,
                f"Validation error: {e}",
                code="schema",
                severity="error",
            )
        ]

    # Step 2: Verify XML generation
    try:
        output = skills_to_prompt([skill_path])
        if not output or not str(output).strip():
            return [
                LintError(
                    path,
                    1,
                    0,
                    "Empty output from to_prompt; no XML generated",
                    code="schema",
                    severity="error",
                )
            ]
    except Exception as e:
        return [
            LintError(
                path,
                1,
                0,
                f"Failed to generate prompt XML: {e}",
                code="schema",
                severity="error",
            )
        ]

    return []


def verify(skill_path: Path) -> Tuple[bool, str, Optional[str]]:
    """
    Verify skill schema and XML generation using skills_ref library.

    Runs two checks:
    1. skills_ref.validate - schema conforms to spec
    2. skills_ref.to_prompt - can generate prompt XML

    Returns:
        Tuple of (passed, message, details)
    """
    errors = verify_errors(skill_path)
    if not errors:
        return True, "Valid schema and generates XML", None

    # verify_errors() is canonical for machine-readable output; preserve legacy
    # verify() tuple messages/details for existing callers.
    message = errors[0].message
    if message in (
        "agentskills CLI not found. Install with: pip install skills-ref",
        "skills-ref not installed. Install with: pip install skills-ref",
    ):
        return (
            False,
            "agentskills CLI not found",
            "Install with: pip install skills-ref",
        )
    if message.startswith("Invalid skill schema: "):
        return False, "Invalid skill schema", message.split(": ", 1)[1]
    if message == "Validation timed out":
        return False, "Validation timed out", None
    if message.startswith("Validation error: "):
        return False, "Validation error", message.split(": ", 1)[1]
    if message.startswith("Failed to generate prompt XML: "):
        return False, "Failed to generate prompt XML", message.split(": ", 1)[1]
    if message in (
        "Empty output from to-prompt; no XML generated",
        "Empty output from to_prompt; no XML generated",
    ):
        return False, "Empty output from to-prompt", "No XML generated"
    if message == "Generation timed out":
        return False, "Generation timed out", None
    if message.startswith("Generation error: "):
        return False, "Generation error", message.split(": ", 1)[1]

    details = "\n".join(e.message for e in errors)
    return False, message, details
