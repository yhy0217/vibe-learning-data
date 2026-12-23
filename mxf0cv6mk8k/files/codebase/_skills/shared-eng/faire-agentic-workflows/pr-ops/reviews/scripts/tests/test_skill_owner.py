"""Tests for skill_owner.py."""

from __future__ import annotations

import json
from pathlib import Path

import pytest
import skill_owner


def test_extract_product_area_from_metadata() -> None:
    assert (
        skill_owner.extract_product_area({"metadata": {"product_area": "SECURITY"}})
        == "SECURITY"
    )


def test_extract_product_area_strips_whitespace() -> None:
    assert (
        skill_owner.extract_product_area({"metadata": {"product_area": "  AI_TOOLS  "}})
        == "AI_TOOLS"
    )


def test_extract_product_area_ignores_top_level_field() -> None:
    assert (
        skill_owner.extract_product_area({"product_area": "SECURITY", "metadata": {}})
        is None
    )


@pytest.mark.parametrize(
    "meta",
    [
        {},
        {"metadata": None},
        {"metadata": []},
        {"metadata": {"product_area": ""}},
        {"metadata": {"product_area": "   "}},
        {"metadata": {"product_area": 123}},
        {"metadata": {"product_area": True}},
    ],
)
def test_extract_product_area_missing_or_invalid(meta: dict) -> None:
    assert skill_owner.extract_product_area(meta) is None


def _write_manifest(path: Path, payload: object) -> Path:
    path.write_text(json.dumps(payload) + "\n", encoding="utf-8")
    return path


def test_load_product_areas_from_merged_skills(tmp_path: Path) -> None:
    path = _write_manifest(
        tmp_path / "selected_skills_with_review_sets.json",
        {
            "merged_skills": [
                {"id": "secret-review", "product_area": "SECURITY"},
                {"id": "review-logic-correctness", "product_area": "AI_TOOLS"},
                {"id": "no-owner", "product_area": None},
            ]
        },
    )
    assert skill_owner.load_product_areas(path) == {
        "secret-review": "SECURITY",
        "review-logic-correctness": "AI_TOOLS",
    }


def test_load_product_areas_keys_sanitized_stem(tmp_path: Path) -> None:
    path = _write_manifest(
        tmp_path / "skills.json",
        {"selected_skills": [{"id": "pod/secret-review", "product_area": "SECURITY"}]},
    )
    areas = skill_owner.load_product_areas(path)
    assert areas["pod/secret-review"] == "SECURITY"
    assert areas["pod_secret-review"] == "SECURITY"


def test_load_product_areas_accepts_bare_array(tmp_path: Path) -> None:
    path = _write_manifest(
        tmp_path / "skills.json",
        [{"id": "languages-python", "product_area": "AI_PLATFORM"}],
    )
    assert skill_owner.load_product_areas(path)["languages-python"] == "AI_PLATFORM"


@pytest.mark.parametrize(
    ("meta", "expected"),
    [
        ({"hidden": True}, True),
        ({"hidden": False}, False),
        ({"hidden": "true"}, False),
        ({"metadata": {"hidden": True}}, False),
        ({}, False),
    ],
)
def test_extract_hidden_requires_top_level_boolean_true(
    meta: dict, expected: bool
) -> None:
    assert skill_owner.extract_hidden(meta) is expected


def test_load_hidden_skills_keys_id_and_stem(tmp_path: Path) -> None:
    path = _write_manifest(
        tmp_path / "skills.json",
        {
            "merged_skills": [
                {"id": "pod/quiet-skill", "hidden": True},
                {"id": "loud-skill", "hidden": False},
                {"id": "unset-skill"},
            ]
        },
    )
    assert skill_owner.load_hidden_skills(path) == {
        "pod/quiet-skill",
        "pod_quiet-skill",
    }


def test_load_hidden_skills_missing_or_malformed(tmp_path: Path) -> None:
    assert skill_owner.load_hidden_skills(None) == frozenset()
    assert skill_owner.load_hidden_skills(tmp_path / "nope.json") == frozenset()
    bad = tmp_path / "bad.json"
    bad.write_text("{not json", encoding="utf-8")
    assert skill_owner.load_hidden_skills(bad) == frozenset()


def test_load_product_areas_missing_or_malformed(tmp_path: Path) -> None:
    assert skill_owner.load_product_areas(None) == {}
    assert skill_owner.load_product_areas(tmp_path / "missing.json") == {}
    bad = tmp_path / "bad.json"
    bad.write_text("{not json", encoding="utf-8")
    assert skill_owner.load_product_areas(bad) == {}


def test_lookup_product_area_falls_back_to_stem() -> None:
    areas = {"pod_secret-review": "SECURITY"}
    assert skill_owner.lookup_product_area("pod/secret-review", areas) == "SECURITY"
    assert skill_owner.lookup_product_area("unknown", areas) is None
    assert skill_owner.lookup_product_area("", areas) is None


@pytest.mark.parametrize(
    "bad_area",
    [
        "ADS)\n[//]: # (faire-review-non-blocking",
        "ADS)\r[//]: # (faire-review-non-blocking",
        "ADS)\u2028[//]: # (faire-review-non-blocking",
        "ADS)",
    ],
)
def test_product_area_rejects_trailer_injection_characters(
    tmp_path: Path, bad_area: str
) -> None:
    """VALI-438 re-check (a): product_area values with line breaks or `)` are
    rejected at skill metadata extraction and manifest loading."""
    assert (
        skill_owner.extract_product_area({"metadata": {"product_area": bad_area}})
        is None
    )
    path = _write_manifest(
        tmp_path / "skills.json",
        {"merged_skills": [{"id": "bad-skill", "product_area": bad_area}]},
    )
    assert skill_owner.load_product_areas(path) == {}


def test_load_shadow_skills_keys_id_and_stem(tmp_path: Path) -> None:
    path = tmp_path / "skills.json"
    path.write_text(
        json.dumps(
            {
                "merged_skills": [
                    {"id": "ns/review-shadow", "enforcement": "shadow"},
                    {"id": "review-gate", "enforcement": "gate"},
                    {"id": "review-unset"},
                    {"id": "review-typo", "enforcement": "Shadow"},
                ]
            }
        ),
        encoding="utf-8",
    )
    assert skill_owner.load_shadow_skills(path) == frozenset(
        {"ns/review-shadow", "ns_review-shadow"}
    )


def test_load_shadow_skills_missing_or_malformed(tmp_path: Path) -> None:
    """Fail-open: no manifest means no skill is treated as shadow."""
    assert skill_owner.load_shadow_skills(None) == frozenset()
    assert skill_owner.load_shadow_skills(tmp_path / "missing.json") == frozenset()
    bad = tmp_path / "bad.json"
    bad.write_text("{not json", encoding="utf-8")
    assert skill_owner.load_shadow_skills(bad) == frozenset()


def test_split_shadow_findings_keeps_order_and_defaults_to_gate() -> None:
    findings = [
        {"id": "1", "skill_id": "review-gate"},
        {"id": "2", "skill_id": "review-shadow"},
        {"id": "3"},
        {"id": "4", "skill_id": " review-shadow "},
        {"id": "5", "skill_id": 7},
    ]
    gate, shadow = skill_owner.split_shadow_findings(
        findings, frozenset({"review-shadow"})
    )
    assert [f["id"] for f in gate] == ["1", "3", "5"]
    assert [f["id"] for f in shadow] == ["2", "4"]
