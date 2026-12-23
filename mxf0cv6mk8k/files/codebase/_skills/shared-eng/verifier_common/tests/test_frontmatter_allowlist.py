"""Tests for shared frontmatter allowlists."""

from verifier_common.frontmatter_allowlist import (
    ALLOWED_PROPERTIES,
    BLOCK_ONLY_REVIEW_FIELDS,
    DEFAULT_REVIEW_ENFORCEMENT,
    FAIRE_REVIEW_BOOL_FIELDS,
    FAIRE_REVIEW_FIELDS,
    QUICK_VALIDATE_ALLOWED_PROPERTIES,
    REVIEW_ENFORCEMENT_VALUES,
    SKILLS_REF_KNOWN_EXTRA_FIELDS,
    SUBJECT_REVIEWER_ENUM_VALUES,
    SUBJECT_REVIEWER_FIELD_SHAPES,
    TOP_LEVEL_ONLY_REVIEW_FIELDS,
)


def test_faire_review_fields_are_allowed() -> None:
    for field in FAIRE_REVIEW_FIELDS:
        assert field in ALLOWED_PROPERTIES
        assert field in QUICK_VALIDATE_ALLOWED_PROPERTIES


def test_skills_ref_known_extra_fields_include_faire_review() -> None:
    assert FAIRE_REVIEW_FIELDS.issubset(SKILLS_REF_KNOWN_EXTRA_FIELDS)


def test_bool_fields_are_subset_of_faire_review_fields() -> None:
    assert FAIRE_REVIEW_BOOL_FIELDS.issubset(FAIRE_REVIEW_FIELDS)
    assert FAIRE_REVIEW_BOOL_FIELDS == {
        "always_review",
        "include_summary",
        "hidden",
        "use_in_faire_review",
    }


def test_review_model_params_is_allowed() -> None:
    """Per-skill model params ride next to review_model at the top level."""
    assert "review_model_params" in FAIRE_REVIEW_FIELDS


def test_use_in_faire_review_is_allowed_boolean_field() -> None:
    assert "use_in_faire_review" in FAIRE_REVIEW_FIELDS
    assert "use_in_faire_review" in FAIRE_REVIEW_BOOL_FIELDS
    assert "use_in_faire_review" in ALLOWED_PROPERTIES


def test_subject_reviewer_block_covers_every_review_field() -> None:
    """The block takes the same names as the legacy top-level fields, except
    the ones that stay top-level only, plus the block-only fields."""
    assert (
        set(SUBJECT_REVIEWER_FIELD_SHAPES)
        == (FAIRE_REVIEW_FIELDS - TOP_LEVEL_ONLY_REVIEW_FIELDS)
        | BLOCK_ONLY_REVIEW_FIELDS
    )


def test_block_only_fields_are_not_top_level_fields() -> None:
    assert BLOCK_ONLY_REVIEW_FIELDS == {"subject", "review_owner_group", "enforcement"}
    assert not BLOCK_ONLY_REVIEW_FIELDS & ALLOWED_PROPERTIES
    assert SUBJECT_REVIEWER_FIELD_SHAPES["subject"] == "str"
    assert SUBJECT_REVIEWER_FIELD_SHAPES["review_owner_group"] == "str"
    assert SUBJECT_REVIEWER_FIELD_SHAPES["enforcement"] == "enum"


def test_enforcement_values() -> None:
    """`enforcement` is `gate` (the default) or `shadow` (VALI-832)."""
    assert REVIEW_ENFORCEMENT_VALUES == ("gate", "shadow")
    assert DEFAULT_REVIEW_ENFORCEMENT in REVIEW_ENFORCEMENT_VALUES
    assert DEFAULT_REVIEW_ENFORCEMENT == "gate"


def test_every_enum_shape_lists_its_values() -> None:
    enums = {k for k, v in SUBJECT_REVIEWER_FIELD_SHAPES.items() if v == "enum"}
    assert enums == set(SUBJECT_REVIEWER_ENUM_VALUES)
    for values in SUBJECT_REVIEWER_ENUM_VALUES.values():
        assert values and all(isinstance(v, str) and v for v in values)


def test_top_level_only_fields() -> None:
    assert TOP_LEVEL_ONLY_REVIEW_FIELDS == {"hidden", "use_in_faire_review"}
    assert not TOP_LEVEL_ONLY_REVIEW_FIELDS & set(SUBJECT_REVIEWER_FIELD_SHAPES)


def test_subject_reviewer_bool_shapes_match_bool_fields() -> None:
    bools = {k for k, v in SUBJECT_REVIEWER_FIELD_SHAPES.items() if v == "bool"}
    assert bools == FAIRE_REVIEW_BOOL_FIELDS - TOP_LEVEL_ONLY_REVIEW_FIELDS
