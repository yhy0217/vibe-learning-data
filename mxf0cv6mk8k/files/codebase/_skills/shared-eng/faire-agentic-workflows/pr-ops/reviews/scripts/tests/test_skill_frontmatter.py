"""Tests for skill_frontmatter.py."""

from __future__ import annotations

import importlib.util
import textwrap
from pathlib import Path

import pytest
import skill_frontmatter


def _write(path: Path, body: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(textwrap.dedent(body).lstrip(), encoding="utf-8")
    return path


def test_extract_yaml_frontmatter_present() -> None:
    text = "---\nname: x\n---\n# Body\n"
    assert skill_frontmatter.extract_yaml_frontmatter(text) == "name: x"


def test_extract_yaml_frontmatter_absent() -> None:
    assert skill_frontmatter.extract_yaml_frontmatter("# Body only") is None


def test_extract_yaml_frontmatter_unterminated() -> None:
    assert skill_frontmatter.extract_yaml_frontmatter("---\nname: x\n") is None


def test_load_frontmatter_parses_mapping(tmp_path: Path) -> None:
    path = _write(
        tmp_path / "SKILL.md",
        """
        ---
        name: my-skill
        scope_filter:
          localization: true
        ---
        # Skill
        """,
    )
    meta = skill_frontmatter.load_frontmatter(path)
    assert meta is not None
    assert meta["name"] == "my-skill"
    assert meta["scope_filter"] == {"localization": True}


def test_load_frontmatter_missing_block(tmp_path: Path) -> None:
    path = _write(tmp_path / "SKILL.md", "# No frontmatter\n")
    assert skill_frontmatter.load_frontmatter(path) is None


def test_load_frontmatter_malformed_yaml(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    path = _write(tmp_path / "SKILL.md", "---\nname: [unterminated\n---\n")
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.load_frontmatter(path) is None
    assert any("malformed YAML" in r.message for r in caplog.records)


def test_load_frontmatter_non_mapping(tmp_path: Path) -> None:
    path = _write(tmp_path / "SKILL.md", "---\n- just\n- a\n- list\n---\n")
    assert skill_frontmatter.load_frontmatter(path) is None


def test_load_frontmatter_unreadable_path(tmp_path: Path) -> None:
    assert skill_frontmatter.load_frontmatter(tmp_path / "nope.md") is None


def test_use_in_faire_review_defaults_to_true() -> None:
    assert skill_frontmatter.use_in_faire_review({}) is True


def test_use_in_faire_review_boolean_values() -> None:
    assert skill_frontmatter.use_in_faire_review({"use_in_faire_review": True})
    assert not skill_frontmatter.use_in_faire_review({"use_in_faire_review": False})


@pytest.mark.parametrize("value", ["false", 0, None, [], {}])
def test_use_in_faire_review_non_boolean_warns_and_is_ignored(
    value: object, caplog: pytest.LogCaptureFixture
) -> None:
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.use_in_faire_review({"use_in_faire_review": value})
    assert "use_in_faire_review" in caplog.text


def _meta(top: dict | None = None, block: object = None) -> dict:
    meta: dict = {"name": "my-skill", **(top or {})}
    if block is not None:
        meta["metadata"] = {"product_area": "AI_TOOLS", "subject-reviewer": block}
    return meta


def test_review_field_reads_legacy_top_level() -> None:
    meta = _meta({"always_review": True})
    assert skill_frontmatter.review_field(meta, "always_review") is True


def test_review_field_reads_block() -> None:
    meta = _meta(block={"file_review_triggers": ["src/**"]})
    assert skill_frontmatter.review_field(meta, "file_review_triggers") == ["src/**"]


def test_review_field_block_wins_over_top_level() -> None:
    meta = _meta({"include_summary": True}, block={"include_summary": False})
    assert skill_frontmatter.review_field(meta, "include_summary") is False


def test_review_field_block_without_field_falls_back_to_top_level() -> None:
    meta = _meta({"review_model": "legacy-model"}, block={"always_review": True})
    assert skill_frontmatter.review_field(meta, "review_model") == "legacy-model"


def test_review_field_explicit_null_in_block_wins() -> None:
    meta = _meta({"scope_filter": {"paths": ["a/**"]}}, block={"scope_filter": None})
    assert skill_frontmatter.review_field(meta, "scope_filter") is None


def test_review_field_default_when_absent() -> None:
    meta = _meta()
    assert skill_frontmatter.review_field(meta, "include_summary", True) is True


def test_use_in_faire_review_is_top_level_only() -> None:
    meta = _meta({"use_in_faire_review": True}, block={"use_in_faire_review": False})
    assert skill_frontmatter.use_in_faire_review(meta) is True
    with pytest.raises(ValueError):
        skill_frontmatter.review_field(meta, "use_in_faire_review")


def test_review_field_non_mapping_block_falls_back(
    caplog: pytest.LogCaptureFixture,
) -> None:
    meta = _meta({"always_review": True}, block=["always_review"])
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.review_field(meta, "always_review") is True
    assert any("subject-reviewer" in r.message for r in caplog.records)


def test_review_field_non_mapping_metadata_falls_back() -> None:
    meta = {"name": "x", "metadata": "oops", "include_summary": True}
    assert skill_frontmatter.review_field(meta, "include_summary") is True


def test_review_field_rejects_unknown_field() -> None:
    with pytest.raises(ValueError):
        skill_frontmatter.review_field(_meta(), "not_a_review_field")


def test_hidden_is_not_a_block_field() -> None:
    """`hidden` stays top-level only for now."""
    assert "hidden" not in skill_frontmatter.REVIEW_FIELDS


def test_block_only_fields_read_from_block() -> None:
    meta = _meta(
        block={"subject": "Tests", "review_owner_group": "@Faire/android-quality"}
    )
    assert skill_frontmatter.review_field(meta, "subject") == "Tests"
    assert (
        skill_frontmatter.review_field(meta, "review_owner_group")
        == "@Faire/android-quality"
    )


def test_block_only_fields_ignore_top_level() -> None:
    meta = _meta({"subject": "Tests", "review_owner_group": "@Faire/x"})
    assert skill_frontmatter.review_field(meta, "subject") is None
    assert skill_frontmatter.review_field(meta, "review_owner_group", "d") == "d"


@pytest.mark.parametrize("value", ["  Data impact  ", "Data impact\n"])
def test_review_str_field_strips_and_accepts_strings(value: str) -> None:
    meta = _meta(block={"subject": value})
    assert skill_frontmatter.review_str_field(meta, "subject") == "Data impact"


@pytest.mark.parametrize("value", ["", "   ", 5, ["Tests"], "Tests\nInjected"])
def test_review_str_field_rejects_bad_values(
    value: object, caplog: pytest.LogCaptureFixture
) -> None:
    meta = _meta(block={"subject": value})
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.review_str_field(meta, "subject") is None
    assert "subject" in caplog.text


def test_review_str_field_absent_is_none_without_warning(
    caplog: pytest.LogCaptureFixture,
) -> None:
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.review_str_field(_meta(), "subject") is None
    assert not caplog.records


# The lint's copy of the block's fields lives in verifier_common; the pipeline
# keeps its own so the runtime doesn't import lint code. Fail when they drift.
_ALLOWLIST_PATH = (
    Path(__file__).resolve().parents[5] / "verifier_common" / "frontmatter_allowlist.py"
)


@pytest.fixture(scope="module")
def frontmatter_allowlist():
    spec = importlib.util.spec_from_file_location(
        "frontmatter_allowlist", _ALLOWLIST_PATH
    )
    assert spec and spec.loader, f"cannot load {_ALLOWLIST_PATH}"
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_block_only_fields_match_lint(frontmatter_allowlist) -> None:
    assert (
        set(skill_frontmatter.BLOCK_ONLY_REVIEW_FIELDS)
        == frontmatter_allowlist.BLOCK_ONLY_REVIEW_FIELDS
    )


def test_block_fields_match_lint_shapes(frontmatter_allowlist) -> None:
    pipeline = set(skill_frontmatter.REVIEW_FIELDS) | set(
        skill_frontmatter.BLOCK_ONLY_REVIEW_FIELDS
    )
    assert pipeline == set(frontmatter_allowlist.SUBJECT_REVIEWER_FIELD_SHAPES)


def test_top_level_only_fields_are_not_block_fields(frontmatter_allowlist) -> None:
    assert not frontmatter_allowlist.TOP_LEVEL_ONLY_REVIEW_FIELDS & set(
        skill_frontmatter.REVIEW_FIELDS
    )


@pytest.mark.parametrize("value", ["gate", "shadow"])
def test_review_enforcement_reads_block(value: str) -> None:
    meta = _meta(block={"enforcement": value})
    assert skill_frontmatter.review_enforcement(meta) == value


def test_review_enforcement_defaults_to_gate(caplog: pytest.LogCaptureFixture) -> None:
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.review_enforcement(_meta()) == "gate"
    assert not caplog.records


def test_review_enforcement_ignores_top_level() -> None:
    """`enforcement` is block-only; a top-level value is not read."""
    meta = _meta({"enforcement": "shadow"})
    assert skill_frontmatter.review_enforcement(meta) == "gate"


@pytest.mark.parametrize("value", ["advisory", "Shadow", "", True, ["shadow"]])
def test_review_enforcement_invalid_falls_back_to_gate(
    value: object, caplog: pytest.LogCaptureFixture
) -> None:
    meta = _meta(block={"enforcement": value})
    with caplog.at_level("WARNING"):
        assert skill_frontmatter.review_enforcement(meta) == "gate"
    assert "enforcement" in caplog.text


def test_review_enforcement_values_match_lint(frontmatter_allowlist) -> None:
    """The pipeline and the lint accept the same `enforcement` values."""
    assert (
        skill_frontmatter.REVIEW_ENFORCEMENT_VALUES
        == frontmatter_allowlist.REVIEW_ENFORCEMENT_VALUES
    )
    assert (
        skill_frontmatter.ENFORCEMENT_GATE
        == frontmatter_allowlist.DEFAULT_REVIEW_ENFORCEMENT
    )
