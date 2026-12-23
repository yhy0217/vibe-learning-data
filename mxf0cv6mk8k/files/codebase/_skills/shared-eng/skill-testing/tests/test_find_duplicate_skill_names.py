"""Tests for catalogue-wide duplicate skill-name discovery."""

import json
from unittest.mock import MagicMock

import find_duplicate_skill_names as finder
import pytest
from check_skill_name_uniqueness import SkillIdentity
from find_duplicate_skill_names import (
    DuplicateNameGroup,
    find_duplicate_name_groups,
    report_to_json,
)


def _skill(
    name: str,
    skill_id: str | None = None,
    *,
    folder_path: str | None = None,
    repo: str | None = None,
) -> SkillIdentity:
    return SkillIdentity(
        name=name,
        skill_id=skill_id,
        folder_path=folder_path,
        repo=repo,
    )


def test_unique_names_produce_no_groups() -> None:
    catalog = [
        _skill("alpha", "id-1"),
        _skill("beta", "id-2"),
    ]

    assert find_duplicate_name_groups(catalog) == []


def test_same_name_different_ids_is_duplicate() -> None:
    first = _skill("shared-name", "id-1", folder_path="skills/a", repo="shared-eng")
    second = _skill("shared-name", "id-2", folder_path="skills/b", repo="frontend")

    assert find_duplicate_name_groups([first, second]) == [
        DuplicateNameGroup(name="shared-name", skills=(first, second))
    ]


def test_name_matching_is_case_insensitive() -> None:
    first = _skill("My-Skill", "id-1")
    second = _skill("my-skill", "id-2")

    groups = find_duplicate_name_groups([first, second])
    assert len(groups) == 1
    assert groups[0].name == "My-Skill"
    assert groups[0].skills == (first, second)


def test_same_id_is_not_a_duplicate() -> None:
    first = _skill("my-skill", "same-id", folder_path="skills/a")
    second = _skill("my-skill", "same-id", folder_path="skills/b")

    assert find_duplicate_name_groups([first, second]) == []


def test_legacy_rows_without_id_dedupe_by_path() -> None:
    first = _skill(
        "legacy-skill",
        None,
        folder_path="skills/legacy-skill",
        repo="shared-eng",
    )
    same_path = _skill(
        "legacy-skill",
        None,
        folder_path="skills/legacy-skill",
        repo="shared-eng",
    )
    other_path = _skill(
        "legacy-skill",
        None,
        folder_path="plugins/other/skills/legacy-skill",
        repo="frontend",
    )

    assert find_duplicate_name_groups([first, same_path]) == []
    assert find_duplicate_name_groups([first, other_path]) == [
        DuplicateNameGroup(name="legacy-skill", skills=(first, other_path))
    ]


def test_multiple_duplicate_groups_are_sorted_by_name() -> None:
    zebra_a = _skill("zebra", "z1")
    zebra_b = _skill("zebra", "z2")
    alpha_a = _skill("alpha", "a1")
    alpha_b = _skill("alpha", "a2")

    groups = find_duplicate_name_groups([zebra_a, zebra_b, alpha_a, alpha_b])
    assert [group.name for group in groups] == ["alpha", "zebra"]


def test_report_to_json_shape() -> None:
    first = _skill("dup", "id-1", folder_path="skills/a", repo="shared-eng")
    second = _skill("dup", "id-2", folder_path="skills/b", repo="frontend")
    groups = find_duplicate_name_groups([first, second])

    assert report_to_json(groups) == {
        "duplicate_count": 1,
        "duplicates": [
            {
                "name": "dup",
                "skill_count": 2,
                "skills": [
                    {
                        "name": "dup",
                        "skill_id": "id-1",
                        "folder_path": "skills/a",
                        "repo": "shared-eng",
                    },
                    {
                        "name": "dup",
                        "skill_id": "id-2",
                        "folder_path": "skills/b",
                        "repo": "frontend",
                    },
                ],
            }
        ],
    }


def test_main_prints_json_report(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    first = _skill("dup", "id-1", folder_path="skills/a", repo="shared-eng")
    second = _skill("dup", "id-2", folder_path="skills/b", repo="frontend")
    connection = MagicMock()
    monkeypatch.setattr(
        finder,
        "connect_to_snowflake",
        MagicMock(return_value=connection),
    )
    connection.__enter__.return_value = connection
    monkeypatch.setattr(finder, "fetch_catalog", lambda _conn: [first, second])

    assert finder.main([]) == 0
    captured = capsys.readouterr()
    payload = json.loads(captured.out)
    assert payload["duplicate_count"] == 1
    assert "Found 1 duplicate skill name" in captured.err


def test_main_fails_when_catalogue_unavailable(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    monkeypatch.setattr(
        finder,
        "connect_to_snowflake",
        MagicMock(side_effect=RuntimeError("Snowflake unavailable")),
    )

    assert finder.main([]) == 1
    assert "Could not query the skill catalogue" in capsys.readouterr().err


def test_main_reports_empty_duplicates(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    connection = MagicMock()
    monkeypatch.setattr(
        finder,
        "connect_to_snowflake",
        MagicMock(return_value=connection),
    )
    connection.__enter__.return_value = connection
    monkeypatch.setattr(
        finder,
        "fetch_catalog",
        lambda _conn: [_skill("unique", "id-1")],
    )

    assert finder.main(["--pretty"]) == 0
    captured = capsys.readouterr()
    assert json.loads(captured.out) == {"duplicate_count": 0, "duplicates": []}
    assert "No duplicate skill names found" in captured.err
