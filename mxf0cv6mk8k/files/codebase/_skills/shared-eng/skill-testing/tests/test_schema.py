"""Tests for the schema verifier."""

import sys
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).parent.parent))

from verifiers import schema

FIXTURES_DIR = Path(__file__).parent / "fixtures"


def test_verify_errors_returns_list():
    """verify_errors returns a list (empty if valid, or LintErrors if invalid/CLI missing)."""
    errors = schema.verify_errors(FIXTURES_DIR / "valid-skill")
    assert isinstance(errors, list)
    # If agentskills is installed: empty; if not: one error about CLI not found
    for e in errors:
        assert hasattr(e, "path")
        assert hasattr(e, "message")
        assert hasattr(e, "code")
        assert e.code == "schema"
        assert hasattr(e, "severity")


def test_verify_errors_missing_dir_returns_errors():
    """Non-existent skill dir yields at least one LintError."""
    errors = schema.verify_errors(Path("/nonexistent/skill/dir"))
    assert len(errors) >= 1
    assert errors[0].code == "schema"
    assert errors[0].message


def test_verify_errors_multiple_validation_errors_become_multiple_lint_errors():
    """When skills_validate returns a list of errors, we get one LintError per item."""
    skill_path = FIXTURES_DIR / "valid-skill"
    mock_errors = ["Missing required field: name", "Invalid frontmatter at line 3"]
    with patch.object(schema, "skills_validate", return_value=mock_errors):
        with patch.object(
            schema, "skills_to_prompt"
        ):  # ensure not None so we use validate path
            errors = schema.verify_errors(skill_path)
    assert len(errors) == 2
    assert errors[0].message == "Missing required field: name"
    assert errors[1].message == "Invalid frontmatter at line 3"
    for e in errors:
        assert e.code == "schema"
        assert e.severity == "error"
        assert e.path == skill_path / "SKILL.md"


def test_known_fields_are_ignored():
    """Errors about known fields (e.g. disable-model-invocation, user-invocable,
    and the discover_skills.py review-trigger fields) are filtered out."""
    skill_path = FIXTURES_DIR / "valid-skill"
    for field in (
        "disable-model-invocation",
        "user-invocable",
        "always_review",
        "include_summary",
        "file_review_triggers",
        "content_review_triggers",
        "review_model",
        "scope_filter",
    ):
        error_msg = f"Unexpected fields in frontmatter: {field}. Only ['allowed-tools', 'compatibility', 'description', 'license', 'metadata', 'name'] are allowed."
        with patch.object(schema, "skills_validate", return_value=[error_msg]):
            with patch.object(schema, "skills_to_prompt", return_value="<xml/>"):
                errors = schema.verify_errors(skill_path)
        assert errors == [], f"Expected {field} to be filtered out"


def test_unknown_fields_still_reported():
    """Errors about genuinely unknown fields are still surfaced."""
    skill_path = FIXTURES_DIR / "valid-skill"
    error_msg = "Unexpected fields in frontmatter: bogus-field. Only ['allowed-tools', 'compatibility', 'description', 'license', 'metadata', 'name'] are allowed."
    with patch.object(schema, "skills_validate", return_value=[error_msg]):
        with patch.object(schema, "skills_to_prompt", return_value="<xml/>"):
            errors = schema.verify_errors(skill_path)
    assert len(errors) == 1
    assert errors[0].message == error_msg


def test_mixed_known_and_unknown_fields_still_reported():
    """When a single error mentions both known and unknown fields, it is still reported."""
    skill_path = FIXTURES_DIR / "valid-skill"
    error_msg = "Unexpected fields in frontmatter: disable-model-invocation, bogus-field. Only ['allowed-tools', 'compatibility', 'description', 'license', 'metadata', 'name'] are allowed."
    with patch.object(schema, "skills_validate", return_value=[error_msg]):
        with patch.object(schema, "skills_to_prompt", return_value="<xml/>"):
            errors = schema.verify_errors(skill_path)
    assert len(errors) == 1
    assert errors[0].message == error_msg
