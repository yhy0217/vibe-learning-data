"""Tests for cross-repository skill-name uniqueness validation."""

import argparse
from pathlib import Path
from unittest.mock import MagicMock

import check_skill_name_uniqueness as validator
import pytest
from check_skill_name_uniqueness import (
    CATALOG_TABLE,
    SkillIdentity,
    _format_catalog_location,
    fetch_catalog,
    find_name_conflicts,
    read_skill_identity,
)


def _skill(name: str, skill_id: str, path: str | None = None) -> SkillIdentity:
    return SkillIdentity(
        name=name, skill_id=skill_id, path=Path(path) if path else None
    )


def test_same_catalogued_name_and_id_is_existing_skill() -> None:
    changed = [_skill("my-skill", "same-id")]
    catalog = [_skill("my-skill", "same-id")]

    assert find_name_conflicts(changed, catalog) == []


def test_same_name_with_different_id_is_conflict() -> None:
    changed = _skill("my-skill", "new-id")
    existing = _skill("my-skill", "existing-id")

    assert find_name_conflicts([changed], [existing]) == [(changed, existing)]


def test_name_matching_is_case_insensitive() -> None:
    changed = _skill("My-Skill", "new-id")
    existing = _skill("my-skill", "existing-id")

    assert find_name_conflicts([changed], [existing]) == [(changed, existing)]


def test_different_name_is_unique() -> None:
    changed = [_skill("new-skill", "new-id")]
    catalog = [_skill("existing-skill", "existing-id")]

    assert find_name_conflicts(changed, catalog) == []


def test_changed_skills_cannot_claim_same_name() -> None:
    first = _skill("shared-name", "first-id", "skills/first")
    second = _skill("SHARED-NAME", "second-id", "plugins/example/skills/second")

    assert find_name_conflicts([first, second], []) == [(second, first)]


def test_read_skill_identity_from_frontmatter(tmp_path: Path) -> None:
    skill_path = tmp_path / "sample"
    skill_path.mkdir()
    (skill_path / "SKILL.md").write_text(
        """---
name: sample-skill
description: A sample skill used in this test.
metadata:
  id: 550e8400-e29b-41d4-a716-446655440000
---

Instructions for the sample skill.
"""
    )

    assert read_skill_identity(skill_path) == SkillIdentity(
        name="sample-skill",
        skill_id="550e8400-e29b-41d4-a716-446655440000",
        path=skill_path,
    )


@pytest.mark.parametrize(
    ("frontmatter", "expected_error"),
    [
        (
            "description: Missing a skill name.\nmetadata:\n  id: existing-id",
            "missing frontmatter name",
        ),
        (
            "name: missing-id\ndescription: Missing an id.\nmetadata: {}",
            "missing metadata.id",
        ),
    ],
)
def test_read_skill_identity_requires_identity_fields(
    tmp_path: Path, frontmatter: str, expected_error: str
) -> None:
    skill_path = tmp_path / "invalid"
    skill_path.mkdir()
    (skill_path / "SKILL.md").write_text(f"---\n{frontmatter}\n---\n\nBody.")

    with pytest.raises(ValueError, match=expected_error):
        read_skill_identity(skill_path)


def test_main_treats_catalogue_unavailability_as_non_blocking(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    skill = _skill("new-skill", "id", "/repo/skills/new-skill")
    monkeypatch.setattr(
        validator,
        "parse_args",
        lambda: argparse.Namespace(paths=[skill.path]),
    )
    monkeypatch.setattr(validator, "read_skill_identity", lambda path: skill)
    monkeypatch.setattr(
        validator,
        "connect_to_snowflake",
        MagicMock(side_effect=RuntimeError("Snowflake unavailable")),
    )

    assert validator.main() == 0
    assert "WARNING: Could not query the skill catalogue" in capsys.readouterr().err


def test_fetch_catalog_supports_skill_prefixed_columns() -> None:
    cursor = MagicMock()
    cursor.description = [("SKILL_NAME",), ("SKILL_ID",)]
    cursor.fetchall.return_value = [("catalogued-skill", "catalogued-id")]
    connection = MagicMock()
    connection.cursor.return_value.__enter__.return_value = cursor

    assert fetch_catalog(connection) == [_skill("catalogued-skill", "catalogued-id")]
    cursor.execute.assert_called_once_with(f"SELECT * FROM {CATALOG_TABLE}")


def test_fetch_catalog_supports_unprefixed_columns() -> None:
    cursor = MagicMock()
    cursor.description = [("NAME",), ("ID",)]
    cursor.fetchall.return_value = [("catalogued-skill", "catalogued-id")]
    connection = MagicMock()
    connection.cursor.return_value.__enter__.return_value = cursor

    assert fetch_catalog(connection) == [_skill("catalogued-skill", "catalogued-id")]


def test_fetch_catalog_rejects_unknown_schema() -> None:
    cursor = MagicMock()
    cursor.description = [("TITLE",), ("UUID",)]
    cursor.fetchall.return_value = [("catalogued-skill", "catalogued-id")]
    connection = MagicMock()
    connection.cursor.return_value.__enter__.return_value = cursor

    with pytest.raises(RuntimeError, match="must contain name and id columns"):
        fetch_catalog(connection)


def test_fetch_catalog_keeps_rows_without_an_id() -> None:
    cursor = MagicMock()
    cursor.description = [
        ("SKILL_NAME",),
        ("SKILL_ID",),
        ("SKILL_FOLDER_PATH",),
        ("REPO",),
    ]
    cursor.fetchall.return_value = [
        ("legacy-skill", None, "skills/legacy-skill", "shared-eng")
    ]
    connection = MagicMock()
    connection.cursor.return_value.__enter__.return_value = cursor

    assert fetch_catalog(connection) == [
        SkillIdentity(
            name="legacy-skill",
            skill_id=None,
            folder_path="skills/legacy-skill",
            repo="shared-eng",
        )
    ]


def test_fetch_catalog_skips_rows_without_a_name() -> None:
    cursor = MagicMock()
    cursor.description = [("SKILL_NAME",), ("SKILL_ID",)]
    cursor.fetchall.return_value = [
        (None, "catalogued-id"),
        ("named-skill", "other-id"),
    ]
    connection = MagicMock()
    connection.cursor.return_value.__enter__.return_value = cursor

    assert fetch_catalog(connection) == [_skill("named-skill", "other-id")]


def test_catalogued_name_without_id_is_conflict() -> None:
    changed = _skill("legacy-skill", "new-id", "skills/other-folder")
    existing = SkillIdentity(
        name="legacy-skill", skill_id=None, folder_path="skills/legacy-skill"
    )

    assert find_name_conflicts([changed], [existing]) == [(changed, existing)]


def test_catalogued_row_without_id_at_same_path_is_same_skill() -> None:
    changed = _skill("legacy-skill", "new-id", "/checkout/repo/skills/legacy-skill")
    existing = SkillIdentity(
        name="legacy-skill", skill_id=None, folder_path="skills/legacy-skill"
    )

    assert find_name_conflicts([changed], [existing]) == []


def test_format_catalog_location_includes_repo_and_path() -> None:
    skill = SkillIdentity(
        name="my-skill",
        skill_id="abc",
        folder_path="skills/my-skill",
        repo="frontend",
    )
    assert _format_catalog_location(skill) == "frontend:skills/my-skill"


def test_format_catalog_location_falls_back_without_repo() -> None:
    skill = SkillIdentity(name="my-skill", folder_path="skills/my-skill")
    assert _format_catalog_location(skill) == "skills/my-skill"
