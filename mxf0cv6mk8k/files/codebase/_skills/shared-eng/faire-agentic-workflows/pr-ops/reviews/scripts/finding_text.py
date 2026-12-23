"""Build a finding's comment text from its fields.

Reviewers write a finding as three fields: `problem_summary` (one line,
required), `problem_details` (optional) and `action` (required). This module
renders them as labeled paragraphs, which is the text sent to PR Bot and
shown in local reviews. GitHub comments use the same labels in their own
layout (`post_github_comments._format_finding`).

Findings written before the three fields existed carry one free-text
`description` instead. `compose_description` returns it unchanged, so every
reader handles both shapes and the prompts can switch without a coordinated
deploy.

Readers build the text from the three fields whenever they are present, so
they see dedup's edits to those fields. `description` holds a copy of that
text for ReviewBench and the evaluator, which read only `description`.
"""

from __future__ import annotations

from collections.abc import Mapping

PROBLEM_LABEL = "Problem"
DESCRIPTION_LABEL = "Description"
ACTION_LABEL = "Suggested action"


def _text(finding: Mapping[str, object], key: str) -> str:
    value = finding.get(key)
    return value.strip() if isinstance(value, str) else ""


def has_structured_text(finding: Mapping[str, object]) -> bool:
    """True when the finding uses the three-field shape."""
    return bool(_text(finding, "problem_summary"))


def structured_fields(finding: Mapping[str, object]) -> tuple[str, str, str]:
    """Return the stripped `problem_summary`, `problem_details` and `action`."""
    return (
        _text(finding, "problem_summary"),
        _text(finding, "problem_details"),
        _text(finding, "action"),
    )


def labeled(label: str, text: str) -> str:
    """Return `text` behind a bold `label`."""
    # A fenced block (e.g. a GitHub ```suggestion) only renders when its fence
    # starts a line, so it goes below the label instead of after it.
    if text.startswith(("```", "~~~")):
        return f"**{label}:**\n\n{text}"
    return f"**{label}:** {text}"


def compose_description(finding: Mapping[str, object]) -> str:
    """Return the finding's text: labeled fields, or the legacy `description`.

    The Description paragraph is left out when `problem_details` is empty.
    Returns an empty string when the finding has neither shape.
    """
    if not has_structured_text(finding):
        return _text(finding, "description")
    parts = [labeled(PROBLEM_LABEL, _text(finding, "problem_summary"))]
    details = _text(finding, "problem_details")
    if details:
        parts.append(labeled(DESCRIPTION_LABEL, details))
    action = _text(finding, "action")
    if action:
        parts.append(labeled(ACTION_LABEL, action))
    return "\n\n".join(parts)
