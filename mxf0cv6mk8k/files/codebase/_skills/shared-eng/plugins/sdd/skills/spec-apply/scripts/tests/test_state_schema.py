"""
Tests for state-schema.json

Validates that the JSON Schema definition for execution-state.json correctly
accepts and rejects task_record shapes — covering all acceptance criteria for
FD-323546 (cancelled status + new nullable fields).

Run: python3 -m pytest spec-driven-development/skills/spec-apply/scripts/tests/
"""

import json
from pathlib import Path

import pytest
from jsonschema import ValidationError as JSValidationError
from jsonschema import validate as jsonschema_validate

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def load_schema() -> dict:
    """Load state-schema.json from its canonical location relative to this file."""
    schema_path = Path(__file__).resolve().parent.parent.parent / "state-schema.json"
    with open(schema_path) as f:
        return json.load(f)


def make_valid_task(**overrides) -> dict:
    """Build a minimal valid task_record fixture (all required fields populated)."""
    base = {
        "title": "Example task",
        "priority": "P1",
        "status": "pending",
        "jira_key": "FD-1234",
        "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234",
        "depends_on": [],
        "repo": "git@github.com:Faire/backend.git",
        "samurai_request_token": None,
        "dispatched_at": None,
        "completed_at": None,
        "last_synced_at": "2026-03-02T00:00:00Z",
    }
    base.update(overrides)
    return base


def make_valid_state(**task_overrides) -> dict:
    """Build a minimal valid execution-state fixture with one task."""
    return {
        "version": "1.0",
        "spec_id": "20260302-test-feature",
        "feature": "Test Feature",
        "jira_project": "FD",
        "jira_epic_key": "FD-100",
        "jira_epic_url": "https://fairewholesale.atlassian.net/browse/FD-100",
        "created_at": "2026-03-02T00:00:00Z",
        "last_synced_at": "2026-03-02T12:00:00Z",
        "tasks": {
            "P1.BE.1": make_valid_task(**task_overrides),
        },
    }


def validate(state: dict) -> None:
    """Validate a state dict against the schema. Raises JSValidationError on failure."""
    schema = load_schema()
    jsonschema_validate(instance=state, schema=schema)


# ---------------------------------------------------------------------------
# AC1: cancelled status validates
# ---------------------------------------------------------------------------


def test_cancelled_status_is_valid():
    """AC1: A task with status='cancelled' must pass schema validation."""
    state = make_valid_state(status="cancelled")
    # Should not raise
    validate(state)


# ---------------------------------------------------------------------------
# AC2: new optional fields accept empty/null values
# ---------------------------------------------------------------------------


def test_new_optional_fields_with_empty_values():
    """AC2: New optional fields with empty/null values must pass validation.

    cancelled_reason, cancelled_at, and jira_comments_synced_at accept null.
    pr_urls accepts an empty list (not null).
    """
    state = make_valid_state(
        cancelled_reason=None,
        cancelled_at=None,
        pr_urls=[],
        jira_comments_synced_at=None,
    )
    validate(state)


# ---------------------------------------------------------------------------
# AC3: omitting new fields is backward compatible
# ---------------------------------------------------------------------------


def test_omitting_new_fields_is_backward_compatible():
    """AC3: A task_record without the four new fields must still validate.

    The new fields are optional (not in required), so existing execution-state.json
    files that predate FD-323546 must continue to pass schema validation unchanged.
    """
    # make_valid_task() produces a record with only the original required fields
    state = make_valid_state()
    task = state["tasks"]["P1.BE.1"]
    # Confirm none of the new fields are present
    for field in (
        "cancelled_reason",
        "cancelled_at",
        "pr_urls",
        "jira_comments_synced_at",
    ):
        assert field not in task, f"Expected {field} to be absent from baseline task"
    validate(state)


# ---------------------------------------------------------------------------
# AC4: invalid status is rejected
# ---------------------------------------------------------------------------


def test_invalid_status_rejected():
    """AC4: A task with an unrecognised status must fail validation."""
    state = make_valid_state(status="unknown_value")
    with pytest.raises(JSValidationError):
        validate(state)


# ---------------------------------------------------------------------------
# Additional: all five valid status values pass
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "status",
    ["pending", "in_progress", "completed", "failed", "cancelled"],
)
def test_all_status_enum_values_valid(status):
    """All status enum values must each pass validation individually."""
    kwargs = {"status": status}
    state = make_valid_state(**kwargs)
    validate(state)


def test_cancelled_with_replaced_by_metadata_valid():
    """A cancelled task may carry replaced_by metadata to indicate it was superseded."""
    state = make_valid_state(
        status="cancelled",
        replaced_by="P1.BE.2",
        replaced_at="2026-03-02T09:00:00Z",
        replaced_reason="Superseded by plan update",
    )
    validate(state)


# ---------------------------------------------------------------------------
# Additional: pr_urls field behaviour
# ---------------------------------------------------------------------------


def test_pr_urls_accepts_string_array():
    """pr_urls with a list of URL strings must pass validation."""
    state = make_valid_state(
        pr_urls=[
            "https://github.com/Faire/backend/pull/1001",
            "https://github.com/Faire/backend/pull/1002",
        ]
    )
    validate(state)


def test_pr_urls_accepts_empty_array():
    """pr_urls as an empty list must pass validation."""
    state = make_valid_state(pr_urls=[])
    validate(state)


def test_pr_urls_rejects_null():
    """pr_urls must not accept null — use empty list [] instead."""
    state = make_valid_state(pr_urls=None)
    with pytest.raises(JSValidationError):
        validate(state)


def test_pr_urls_rejects_non_string_items():
    """pr_urls containing non-string items must fail validation."""
    state = make_valid_state(pr_urls=[123, 456])
    with pytest.raises(JSValidationError):
        validate(state)


# ---------------------------------------------------------------------------
# Additional: cancelled_at field behaviour
# ---------------------------------------------------------------------------


def test_cancelled_at_accepts_valid_datetime():
    """cancelled_at with a valid ISO 8601 datetime string must pass."""
    state = make_valid_state(
        status="cancelled",
        cancelled_at="2026-03-02T09:00:00Z",
    )
    validate(state)


# ---------------------------------------------------------------------------
# Additional: branch_name and pull_number (PR metadata on task_record)
# ---------------------------------------------------------------------------


def test_branch_name_and_pull_number_accepts_populated_values():
    """branch_name (string) and pull_number (positive int) may be set when a PR exists."""
    state = make_valid_state(
        branch_name="feature/my-branch",
        pull_number=42,
    )
    validate(state)


def test_branch_name_and_pull_number_accepts_null():
    """branch_name and pull_number may be null before branch/PR exist."""
    state = make_valid_state(
        branch_name=None,
        pull_number=None,
    )
    validate(state)


# ---------------------------------------------------------------------------
# Retro deviation record behaviour
# ---------------------------------------------------------------------------


def test_deviation_field_accepts_null():
    """deviation is optional and may be null (unreviewed tasks)."""
    state = make_valid_state(deviation=None)
    validate(state)


def test_deviation_field_accepts_valid_record():
    """A fully populated deviation record must pass validation."""
    deviation = {
        "analyzed_at": "2026-04-08T00:00:00Z",
        "summary": "Added an index after review feedback; adjusted query shape.",
        "categories": {
            "scope_changes": ["Added composite index migration"],
            "design_decisions": ["Use composite index for common query pattern"],
            "new_context": ["New helper function for exclusion lookup"],
            "plan_gaps": ["Original plan did not mention indexing needs"],
        },
        "files_planned": ["db/migrations/*", "services/exclusions.py"],
        "files_actual": [
            "db/migrations/20260408_add_index.sql",
            "services/exclusions.py",
        ],
        "pr_url": "https://github.com/Faire/backend/pull/1001",
    }
    state = make_valid_state(deviation=deviation)
    validate(state)


def test_deviation_rejects_advisories_property():
    """advisories was removed from deviation_record in favour of /spec-plan-update.

    Retro mode is capture-only; downstream-task guidance lives in the future
    /spec-plan-update skill (FD-336821). The schema must reject any stray
    advisories[] field on a deviation record.
    """
    deviation = {
        "analyzed_at": "2026-04-08T00:00:00Z",
        "summary": "x",
        "categories": {
            "scope_changes": [],
            "design_decisions": [],
            "new_context": [],
            "plan_gaps": [],
        },
        "advisories": [
            {"target_task_id": "P1.BE.2", "advisory": "anything"},
        ],
        "files_planned": [],
        "files_actual": [],
        "pr_url": "https://github.com/Faire/backend/pull/1001",
    }
    state = make_valid_state(deviation=deviation)
    with pytest.raises(JSValidationError):
        validate(state)


def test_deviation_rejects_unknown_properties():
    """deviation_record has additionalProperties: false."""
    deviation = {
        "analyzed_at": "2026-04-08T00:00:00Z",
        "summary": "x",
        "categories": {
            "scope_changes": [],
            "design_decisions": [],
            "new_context": [],
            "plan_gaps": [],
        },
        "files_planned": [],
        "files_actual": [],
        "pr_url": "https://github.com/Faire/backend/pull/1001",
        "extra": "nope",
    }
    state = make_valid_state(deviation=deviation)
    with pytest.raises(JSValidationError):
        validate(state)


@pytest.mark.parametrize("bad_pull_number", [0, -1, "1001"])
def test_pull_number_rejects_invalid_values(bad_pull_number):
    """pull_number must be null or a positive integer."""
    state = make_valid_state(pull_number=bad_pull_number)
    with pytest.raises(JSValidationError):
        validate(state)


def test_task_record_rejects_unknown_properties():
    """additionalProperties: false — stray keys on a task must fail."""
    state = make_valid_state()
    state["tasks"]["P1.BE.1"]["not_a_schema_field"] = "x"
    with pytest.raises(JSValidationError):
        validate(state)


# ---------------------------------------------------------------------------
# Additional: examples in schema validate against itself
# ---------------------------------------------------------------------------


def test_existing_example_validates():
    """The examples[] array in state-schema.json must each be schema-valid."""
    schema = load_schema()
    examples = schema.get("examples", [])
    assert len(examples) > 0, "Schema must contain at least one example"
    for example in examples:
        jsonschema_validate(instance=example, schema=schema)


# ---------------------------------------------------------------------------
# Additional: schema version constant is unchanged
# ---------------------------------------------------------------------------


def test_schema_version_unchanged():
    """The version constant must still be '1.0' — no version bump for additive changes."""
    schema = load_schema()
    version_prop = schema["properties"]["version"]
    assert (
        version_prop.get("const") == "1.0"
    ), "Schema version const must remain '1.0' for backward-compatible additive changes"
