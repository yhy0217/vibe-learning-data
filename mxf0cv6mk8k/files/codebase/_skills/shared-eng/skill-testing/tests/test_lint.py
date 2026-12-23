"""Tests for the lint verifier."""

import sys
from pathlib import Path

import pytest

# Add parent to path for imports
sys.path.insert(0, str(Path(__file__).parent.parent))

from verifiers import lint

FIXTURES_DIR = Path(__file__).parent / "fixtures"


class TestParseSkillMd:
    """Tests for parse_skill_md function."""

    def test_parses_valid_skill(self):
        skill = lint.parse_skill_md(FIXTURES_DIR / "valid-skill")

        assert skill["name"] == "valid-skill"
        assert "Demonstrate" in skill["description"]
        assert "## Usage" in skill["body"]
        assert skill["_path"] == FIXTURES_DIR / "valid-skill"

    def test_parses_invalid_skill(self):
        skill = lint.parse_skill_md(FIXTURES_DIR / "invalid-skill")

        assert skill["name"] == "invalid-skill"
        assert skill["description"] == "bad"


class TestCheckBodyMaxLines:
    """Tests for body max lines check."""

    def test_passes_short_body(self):
        skill = {"body": "line\n" * 100}
        passed, msg = lint.check_body_max_lines(skill, {"max_lines": 500})
        assert passed is True
        assert "100 lines" in msg

    def test_fails_body_over_limit(self):
        skill = {"body": "line\n" * 501}
        passed, msg = lint.check_body_max_lines(skill, {"max_lines": 500})
        assert passed is False
        assert "501 lines" in msg
        assert "references/" in msg

    def test_passes_exactly_at_limit(self):
        skill = {"body": "line\n" * 500}
        passed, msg = lint.check_body_max_lines(skill, {"max_lines": 500})
        assert passed is True

    def test_uses_default_limit(self):
        skill = {"body": "line\n" * 501}
        passed, msg = lint.check_body_max_lines(skill, {})
        assert passed is False


class TestCheckDescriptionMinLength:
    """Tests for description length check."""

    def test_passes_long_description(self):
        skill = {"description": "This is a sufficiently long description"}
        passed, msg = lint.check_description_min_length(skill, {"min_length": 10})
        assert passed is True

    def test_fails_short_description(self):
        skill = {"description": "bad"}
        passed, msg = lint.check_description_min_length(skill, {"min_length": 10})
        assert passed is False
        assert "3 chars" in msg


class TestCheckInternalLinks:
    """Tests for internal link validation."""

    def test_passes_valid_internal_link(self):
        # Create a skill dict with _path pointing to valid-skill fixture
        skill = lint.parse_skill_md(FIXTURES_DIR / "valid-skill")
        passed, msg = lint.check_internal_links(skill, {})
        assert passed is True

    def test_fails_broken_internal_link(self):
        skill = lint.parse_skill_md(FIXTURES_DIR / "broken-links")
        passed, msg = lint.check_internal_links(skill, {})
        assert passed is False
        assert "missing-file.yaml" in msg


class TestVerifyErrors:
    """Tests for verify_errors returning List[LintError]."""

    def test_valid_skill_returns_empty(self):
        errors = lint.verify_errors(FIXTURES_DIR / "valid-skill")
        assert errors == []

    def test_invalid_skill_returns_lint_errors(self):
        errors = lint.verify_errors(FIXTURES_DIR / "invalid-skill")
        assert len(errors) >= 1
        for e in errors:
            assert hasattr(e, "path")
            assert hasattr(e, "message")
            assert hasattr(e, "code")
            assert e.code == "lint" or e.code  # rule id or "lint"
            assert e.severity in ("error", "warning")

    def test_broken_links_returns_lint_errors(self):
        errors = lint.verify_errors(FIXTURES_DIR / "broken-links")
        assert len(errors) >= 1
        assert any("missing-file" in e.message.lower() for e in errors)


class TestVerify:
    """Integration tests for the verify function."""

    def test_valid_skill_passes(self):
        passed, msg, details = lint.verify(FIXTURES_DIR / "valid-skill")
        assert passed is True
        assert "passed" in msg.lower() or "error" not in msg.lower()

    def test_invalid_skill_fails(self):
        passed, msg, details = lint.verify(FIXTURES_DIR / "invalid-skill")
        assert passed is False
        assert "error" in msg.lower()

    def test_broken_links_fails(self):
        passed, msg, details = lint.verify(FIXTURES_DIR / "broken-links")
        assert passed is False
        assert details is not None
        assert "missing-file" in details.lower()


class TestBodyMinLength:
    """Tests for body length check."""

    def test_passes_long_body(self):
        skill = {"body": "x" * 100}
        passed, msg = lint.check_body_min_length(skill, {"min_length": 50})
        assert passed is True

    def test_fails_short_body(self):
        skill = {"body": "short"}
        passed, msg = lint.check_body_min_length(skill, {"min_length": 50})
        assert passed is False


class TestCheckDirectoryNameMatches:
    """Tests for directory name matching frontmatter name."""

    def test_passes_when_directory_name_matches(self):
        skill = lint.parse_skill_md(FIXTURES_DIR / "valid-skill")
        passed, msg = lint.check_directory_name_matches(skill, {})
        assert passed is True
        assert "valid-skill" in msg

    def test_fails_when_directory_name_differs(self):
        skill = lint.parse_skill_md(FIXTURES_DIR / "wrong-dirname")
        passed, msg = lint.check_directory_name_matches(skill, {})
        assert passed is False
        assert "wrong-dirname" in msg
        assert "wrong-dirname-mismatch" in msg

    def test_skips_without_path(self):
        skill = {"name": "some-skill", "_path": None}
        passed, msg = lint.check_directory_name_matches(skill, {})
        assert passed is True
        assert "Skipped" in msg

    def test_skips_without_name(self):
        skill = {"name": "", "_path": FIXTURES_DIR / "valid-skill"}
        passed, msg = lint.check_directory_name_matches(skill, {})
        assert passed is True
        assert "Skipped" in msg


class TestVerifyErrorsDirectoryName:
    """Integration tests for directory-name-matches via verify_errors."""

    def test_wrong_dirname_returns_lint_error(self):
        errors = lint.verify_errors(FIXTURES_DIR / "wrong-dirname")
        codes = [e.code for e in errors]
        assert any("directory-name-matches" in c for c in codes)

    def test_valid_skill_no_dirname_error(self):
        errors = lint.verify_errors(FIXTURES_DIR / "valid-skill")
        codes = [e.code for e in errors]
        assert not any("directory-name-matches" in c for c in codes)


class TestCheckMetadataProductArea:
    """Tests for metadata.product_area validation."""

    def test_passes_valid_product_area(self):
        skill = {"frontmatter": {"metadata": {"product_area": "WEB_PLATFORM"}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is True
        assert "WEB_PLATFORM" in msg

    def test_passes_mixed_case_product_area(self):
        skill = {"frontmatter": {"metadata": {"product_area": "Web_Platform"}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is True

    def test_fails_missing_metadata(self):
        skill = {"frontmatter": {}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is False
        assert "Missing" in msg
        assert "metadata.product_area" in msg

    def test_fails_missing_product_area(self):
        skill = {"frontmatter": {"metadata": {}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is False
        assert "Missing" in msg

    def test_fails_empty_string(self):
        skill = {"frontmatter": {"metadata": {"product_area": ""}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is False
        assert "non-empty string" in msg

    def test_fails_whitespace_only(self):
        skill = {"frontmatter": {"metadata": {"product_area": "   "}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is False
        assert "non-empty string" in msg

    def test_fails_non_string_type(self):
        skill = {"frontmatter": {"metadata": {"product_area": 123}}}
        passed, msg = lint.check_metadata_product_area(skill, {})
        assert passed is False
        assert "non-empty string" in msg


class TestCheckMetadataSkillId:
    """Tests for metadata.id UUID validation."""

    def test_passes_valid_uuid(self):
        skill = {
            "frontmatter": {
                "metadata": {
                    "product_area": "AI_TOOLS",
                    "id": "550e8400-e29b-41d4-a716-446655440000",
                    "version": 1,
                }
            }
        }
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is True
        assert "550e8400" in msg

    def test_passes_uppercase_uuid(self):
        skill = {
            "frontmatter": {"metadata": {"id": "550E8400-E29B-41D4-A716-446655440000"}}
        }
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is True

    def test_fails_missing_metadata(self):
        skill = {"frontmatter": {}}
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is False
        assert "metadata.id" in msg

    def test_fails_missing_id(self):
        skill = {"frontmatter": {"metadata": {"product_area": "AI_TOOLS"}}}
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is False
        assert "metadata.id" in msg

    def test_fails_non_uuid_string(self):
        skill = {"frontmatter": {"metadata": {"id": "my-skill-name"}}}
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is False
        assert "valid UUID" in msg

    def test_fails_empty_string(self):
        skill = {"frontmatter": {"metadata": {"id": ""}}}
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is False

    def test_fails_non_string_type(self):
        skill = {"frontmatter": {"metadata": {"id": 12345}}}
        passed, msg = lint.check_metadata_skill_id(skill, {})
        assert passed is False


class TestCheckMetadataSkillVersion:
    """Tests for metadata.version integer validation."""

    def test_passes_version_one(self):
        skill = {"frontmatter": {"metadata": {"version": 1}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is True
        assert "1" in msg

    def test_passes_higher_version(self):
        skill = {"frontmatter": {"metadata": {"version": 7}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is True

    def test_fails_missing_metadata(self):
        skill = {"frontmatter": {}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False
        assert "metadata.version" in msg

    def test_fails_missing_version(self):
        skill = {"frontmatter": {"metadata": {"product_area": "AI_TOOLS"}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False
        assert "metadata.version" in msg

    def test_fails_zero(self):
        skill = {"frontmatter": {"metadata": {"version": 0}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False
        assert ">= 1" in msg

    def test_fails_negative(self):
        skill = {"frontmatter": {"metadata": {"version": -1}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False

    def test_fails_string_version(self):
        skill = {"frontmatter": {"metadata": {"version": "1"}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False
        assert "integer" in msg

    def test_fails_float_version(self):
        skill = {"frontmatter": {"metadata": {"version": 1.5}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False

    def test_fails_bool_version(self):
        # bool is a subclass of int in Python — must be explicitly rejected
        skill = {"frontmatter": {"metadata": {"version": True}}}
        passed, msg = lint.check_metadata_skill_version(skill, {})
        assert passed is False


class TestCheckFlatSkillsStructure:
    """Tests for flat skills directory structure validation."""

    def test_passes_flat_skill(self):
        """A skill directly under skills/ is valid."""
        skill = {"_path": Path("/repo/skills/my-skill")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "OK" in msg

    def test_fails_nested_skill(self):
        """A skill nested two levels under skills/ is invalid."""
        skill = {"_path": Path("/repo/skills/category/my-skill")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is False
        assert "Nested skill detected" in msg
        assert "skills/category/my-skill" in msg
        assert "category-my-skill" in msg  # suggested flattened name

    def test_passes_prefixed_skills_folder(self):
        """A skill directly under foo-bar/skills/ is valid."""
        skill = {"_path": Path("/repo/foo-bar/skills/my-skill")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "OK" in msg

    def test_fails_nested_under_prefixed_skills(self):
        """A skill nested two levels under foo-bar/skills/ is invalid."""
        skill = {"_path": Path("/repo/foo-bar/skills/category/my-skill")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is False
        assert "Nested skill detected" in msg
        assert "category-my-skill" in msg  # suggested flattened name

    def test_passes_no_skills_ancestor(self):
        """A skill not inside any skills/ folder is skipped (passes)."""
        skill = {"_path": Path("/repo/some/other/path/my-skill")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "Not inside a skills/" in msg

    def test_passes_no_path_context(self):
        """A skill with no _path key is skipped (passes)."""
        skill = {}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "Skipped" in msg

    def test_passes_none_path_context(self):
        """A skill with _path=None is skipped (passes)."""
        skill = {"_path": None}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "Skipped" in msg

    def test_fails_deeply_nested_skill(self):
        """A skill three or more levels deep under skills/ is invalid."""
        skill = {"_path": Path("/repo/skills/a/b/c")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is False
        assert "Nested skill detected" in msg
        assert "a-b-c" in msg  # suggested flattened name

    def test_passes_spec_driven_development_skills(self):
        """Skills under spec-driven-development/skills/ at flat depth are valid."""
        skill = {"_path": Path("/repo/spec-driven-development/skills/spec-apply")}
        passed, msg = lint.check_flat_skills_structure(skill, {})
        assert passed is True
        assert "OK" in msg


if __name__ == "__main__":
    pytest.main([__file__, "-v"])


class TestCheckSubjectReviewerBlockShape:
    """Tests for the metadata.subject-reviewer block shape check."""

    @staticmethod
    def _skill(block=None, *, with_block=True):
        metadata = {"product_area": "AI_TOOLS"}
        if with_block:
            metadata["subject-reviewer"] = block
        return {"frontmatter": {"name": "s", "metadata": metadata}}

    def test_passes_without_block(self):
        passed, _ = lint.check_subject_reviewer_block_shape(
            self._skill(with_block=False), {}
        )
        assert passed is True

    def test_passes_without_metadata(self):
        passed, _ = lint.check_subject_reviewer_block_shape({"frontmatter": {}}, {})
        assert passed is True

    def test_passes_well_formed_block(self):
        block = {
            "always_review": False,
            "include_summary": True,
            "file_review_triggers": ["src/**/*.py"],
            "content_review_triggers": [r"TODO\(\w+\)"],
            "review_model": "claude-sonnet-5-5",
            "review_model_params": {"effort": "high"},
            "scope_filter": {"paths": ["src/**"]},
        }
        passed, msg = lint.check_subject_reviewer_block_shape(self._skill(block), {})
        assert passed is True, msg

    def test_passes_subject_skill_template_block(self):
        """The VALI-831 fields from the subject skill template pass."""
        block = {
            "subject": "Accessibility",
            "always_review": True,
            "include_summary": True,
            "review_owner_group": "@Faire/accessibility",
        }
        passed, msg = lint.check_subject_reviewer_block_shape(self._skill(block), {})
        assert passed is True, msg

    @pytest.mark.parametrize("value", ["gate", "shadow"])
    def test_passes_enforcement_value(self, value):
        block = {"always_review": True, "enforcement": value}
        passed, msg = lint.check_subject_reviewer_block_shape(self._skill(block), {})
        assert passed is True, msg

    @pytest.mark.parametrize("value", ["advisory", "Shadow", "", True, ["shadow"]])
    def test_fails_other_enforcement_value(self, value):
        block = {"always_review": True, "enforcement": value}
        passed, msg = lint.check_subject_reviewer_block_shape(self._skill(block), {})
        assert passed is False
        assert (
            "metadata.subject-reviewer.enforcement must be one of gate, shadow" in msg
        )

    def test_fails_non_mapping_block(self):
        passed, msg = lint.check_subject_reviewer_block_shape(
            self._skill(["always_review"]), {}
        )
        assert passed is False
        assert "must be a mapping" in msg

    def test_fails_unknown_field(self):
        passed, msg = lint.check_subject_reviewer_block_shape(
            self._skill({"review-type": "blocking"}), {}
        )
        assert passed is False
        assert "Unknown field(s)" in msg
        assert "review-type" in msg

    @pytest.mark.parametrize(
        ("field", "value", "expected"),
        [
            ("include_summary", "true", "must be true or false"),
            ("always_review", 1, "must be true or false"),
            ("file_review_triggers", "src/**", "must be a list of strings"),
            ("content_review_triggers", ["ok", 3], "must be a list of strings"),
            ("content_review_triggers", ["(unclosed"], "invalid regex"),
            ("review_model", "", "must be a non-empty string"),
            ("review_model_params", ["effort"], "must be a mapping"),
            ("scope_filter", True, "must be a mapping"),
            ("subject", "", "must be a non-empty string"),
            ("review_owner_group", ["@Faire/a"], "must be a non-empty string"),
            ("subject", "Two\nlines", "must be one line"),
            ("subject", "Two\u2028lines", "must be one line"),
        ],
    )
    def test_fails_wrong_type(self, field, value, expected):
        passed, msg = lint.check_subject_reviewer_block_shape(
            self._skill({field: value}), {}
        )
        assert passed is False
        assert expected in msg
        assert f"metadata.subject-reviewer.{field}" in msg

    @pytest.mark.parametrize("field", ["hidden", "use_in_faire_review"])
    def test_top_level_only_field_is_rejected_in_block(self, field):
        """`hidden` and `use_in_faire_review` stay top-level only."""
        passed, msg = lint.check_subject_reviewer_block_shape(
            self._skill({field: True}), {}
        )
        assert passed is False
        assert f"{field} must be set at the top level" in msg
        assert "Unknown field(s)" not in msg

    def test_reports_every_problem(self):
        passed, msg = lint.check_subject_reviewer_block_shape(
            self._skill({"always_review": "yes", "bogus": 1, "review_model": 5}), {}
        )
        assert passed is False
        assert "bogus" in msg
        assert "always_review" in msg
        assert "review_model" in msg

    def test_rule_is_registered(self):
        rule_ids = {r["id"] for r in lint.load_rules(Path("."))}
        assert "subject-reviewer-block-shape" in rule_ids
        assert "subject_reviewer_block_shape" in lint.CHECKS


class TestCheckNoLegacyReviewFields:
    """Tests for the no-legacy-review-fields check."""

    @staticmethod
    def _repo_skill(tmp_path, name, allowlist=None):
        repo = tmp_path / "repo"
        (repo / ".git").mkdir(parents=True)
        skill_dir = repo / ".agents" / "skills" / name
        skill_dir.mkdir(parents=True)
        if allowlist is not None:
            path = repo / ".agents" / "legacy-review-fields.txt"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(allowlist)
        return skill_dir

    @staticmethod
    def _skill(skill_dir, frontmatter):
        return {
            "name": frontmatter.get("name"),
            "frontmatter": frontmatter,
            "_path": skill_dir,
        }

    def test_passes_without_review_fields(self, tmp_path):
        skill_dir = self._repo_skill(tmp_path, "plain")
        passed, _ = lint.check_no_legacy_review_fields(
            self._skill(skill_dir, {"name": "plain"}), {}
        )
        assert passed is True

    def test_passes_with_block_only(self, tmp_path):
        skill_dir = self._repo_skill(tmp_path, "blocky")
        fm = {
            "name": "blocky",
            "metadata": {"subject-reviewer": {"always_review": True}},
        }
        passed, _ = lint.check_no_legacy_review_fields(self._skill(skill_dir, fm), {})
        assert passed is True

    def test_fails_new_skill_with_top_level_fields(self, tmp_path):
        skill_dir = self._repo_skill(tmp_path, "newbie", allowlist="other-skill\n")
        fm = {"name": "newbie", "always_review": True, "include_summary": True}
        passed, msg = lint.check_no_legacy_review_fields(self._skill(skill_dir, fm), {})
        assert passed is False
        assert "always_review, include_summary" in msg
        assert "metadata.subject-reviewer" in msg

    @pytest.mark.parametrize("field", ["hidden", "use_in_faire_review"])
    def test_passes_top_level_only_field(self, tmp_path, field):
        """`hidden` and `use_in_faire_review` stay top-level only, so they never warn."""
        skill_dir = self._repo_skill(tmp_path, "quiet")
        fm = {"name": "quiet", field: True}
        passed, _ = lint.check_no_legacy_review_fields(self._skill(skill_dir, fm), {})
        assert passed is True

    def test_fails_when_repo_has_no_allowlist(self, tmp_path):
        skill_dir = self._repo_skill(tmp_path, "old")
        fm = {"name": "old", "file_review_triggers": ["**"]}
        passed, _ = lint.check_no_legacy_review_fields(self._skill(skill_dir, fm), {})
        assert passed is False

    def test_passes_grandfathered_skill(self, tmp_path):
        skill_dir = self._repo_skill(
            tmp_path, "old", allowlist="# comment\n\nold  # migrate later\n"
        )
        fm = {"name": "old", "always_review": True}
        passed, msg = lint.check_no_legacy_review_fields(self._skill(skill_dir, fm), {})
        assert passed is True
        assert "grandfathered" in msg

    def test_custom_allowlist_path(self, tmp_path):
        skill_dir = self._repo_skill(tmp_path, "old")
        custom = tmp_path / "repo" / "lint" / "legacy.txt"
        custom.parent.mkdir()
        custom.write_text("old\n")
        fm = {"name": "old", "always_review": True}
        passed, _ = lint.check_no_legacy_review_fields(
            self._skill(skill_dir, fm), {"allowlist": "lint/legacy.txt"}
        )
        assert passed is True

    def test_rule_is_a_registered_warning(self):
        rules = {r["id"]: r for r in lint.load_rules(Path("."))}
        assert rules["no-legacy-review-fields"]["severity"] == "warning"
        assert "no_legacy_review_fields" in lint.CHECKS

    def test_shared_eng_allowlist_covers_existing_legacy_skills(self):
        """Every shared-eng skill with top-level review fields is grandfathered."""
        repo_root = Path(__file__).resolve().parents[2]
        offenders = []
        for skill_md in repo_root.glob("**/SKILL.md"):
            rel = skill_md.relative_to(repo_root).as_posix()
            if "/tests/" in rel or "/fixtures/" in rel or "/examples/" in rel:
                continue
            if "node_modules" in rel or rel.startswith("."):
                continue
            skill = lint.parse_skill_md(skill_md.parent)
            passed, msg = lint.check_no_legacy_review_fields(skill, {})
            if not passed:
                offenders.append(f"{rel}: {msg}")
        assert offenders == []


class TestCheckSubjectReviewerRequiredFields:
    """Tests for the subject-reviewer-required-fields rule (VALI-831)."""

    PARAMS = {"max_subject_words": 3, "max_subject_chars": 30}

    def _skill(self, block, body="# Skill\n", path=None):
        skill = {
            "frontmatter": {"metadata": {"subject-reviewer": block}},
            "body": body,
        }
        if path is not None:
            skill["_path"] = path
        return skill

    def _check(self, skill):
        return lint.check_subject_reviewer_required_fields(skill, self.PARAMS)

    def test_passes_without_block(self):
        passed, _ = self._check({"frontmatter": {"metadata": {}}, "body": ""})
        assert passed is True

    def test_passes_with_subject(self):
        passed, msg = self._check(self._skill({"subject": "Data impact"}))
        assert passed is True, msg

    def test_fails_without_subject(self):
        passed, msg = self._check(self._skill({"always_review": True}))
        assert passed is False
        assert "subject is required" in msg

    @pytest.mark.parametrize(
        "subject",
        ["Four words are here", "A very long subject label over thirty"],
    )
    def test_fails_long_subject(self, subject):
        passed, msg = self._check(self._skill({"subject": subject}))
        assert passed is False
        assert "too long" in msg

    def test_wrong_subject_type_is_left_to_shape_rule(self):
        passed, _ = self._check(self._skill({"subject": 5}))
        assert passed is True

    @pytest.mark.parametrize(
        "group", ["android-quality", "@Faire", "Faire/android-quality", "@Faire/a b"]
    )
    def test_fails_group_that_is_not_a_team(self, group):
        passed, msg = self._check(
            self._skill({"subject": "Tests", "review_owner_group": group})
        )
        assert passed is False
        assert "must be a GitHub team" in msg

    def test_fails_expert_review_rule_without_group(self):
        body = "| `expert-review/new-api` | Expert review | New public API |\n"
        passed, msg = self._check(self._skill({"subject": "Contracts"}, body=body))
        assert passed is False
        assert "review_owner_group is required" in msg

    def test_passes_expert_review_rule_with_group(self):
        body = "| `expert-review/new-api` | Expert review | New public API |\n"
        block = {"subject": "Contracts", "review_owner_group": "@Faire/api-owners"}
        passed, msg = self._check(self._skill(block, body=body))
        assert passed is True, msg

    def test_fails_high_risk_area_in_references_without_group(self, tmp_path):
        refs = tmp_path / "references"
        refs.mkdir()
        (refs / "rubric.md").write_text(
            "# Rubric\n\n## High-risk areas\n\n- `payments/**`: money movement\n"
        )
        passed, msg = self._check(self._skill({"subject": "Payments"}, path=tmp_path))
        assert passed is False
        assert "review_owner_group is required" in msg

    def test_template_placeholders_do_not_count(self, tmp_path):
        refs = tmp_path / "references"
        refs.mkdir()
        (refs / "rubric.md").write_text(
            "## High-risk areas\n\n- <path or kind of change>: <what>\n\n"
            "| `expert-review/<name>` | Expert review |\n"
        )
        passed, msg = self._check(self._skill({"subject": "Tests"}, path=tmp_path))
        assert passed is True, msg

    def test_empty_high_risk_section_does_not_count(self):
        body = "## High-risk areas\n\nNone.\n\n## Not findings\n\n- style\n"
        passed, msg = self._check(self._skill({"subject": "Tests"}, body=body))
        assert passed is True, msg

    def test_reads_references_when_path_is_skill_md(self, tmp_path):
        refs = tmp_path / "references"
        refs.mkdir()
        (refs / "rubric.md").write_text("| `expert-review/new-api` | Expert |\n")
        skill_md = tmp_path / "SKILL.md"
        skill_md.write_text("---\nname: x\n---\n")
        passed, msg = self._check(self._skill({"subject": "API"}, path=skill_md))
        assert passed is False
        assert "review_owner_group is required" in msg

    def test_high_risk_items_under_sub_heading_count(self):
        body = (
            "## High-risk areas\n\n### Payments\n\n```sh\n# a shell comment\n```\n"
            "\n- `payments/**`: money movement\n\n## Not findings\n"
        )
        passed, msg = self._check(self._skill({"subject": "Payments"}, body=body))
        assert passed is False
        assert "review_owner_group is required" in msg

    def test_next_same_level_heading_ends_high_risk_section(self):
        body = "## High-risk areas\n\n## Not findings\n\n- style nits\n"
        passed, msg = self._check(self._skill({"subject": "Tests"}, body=body))
        assert passed is True, msg

    @pytest.mark.parametrize(
        "item",
        [
            "None",
            "N/A",
            "_none_",
            "none.",
            "None: nothing needs an expert",
            "None identified",
        ],
    )
    def test_none_bullet_does_not_count(self, item):
        body = f"## High-risk areas\n\n- {item}\n"
        passed, msg = self._check(self._skill({"subject": "Tests"}, body=body))
        assert passed is True, msg

    def test_fenced_bullets_do_not_count(self):
        body = "## High-risk areas\n\n```yaml\n- example: item\n```\n"
        passed, msg = self._check(self._skill({"subject": "Tests"}, body=body))
        assert passed is True, msg

    def test_bullet_starting_with_none_like_word_counts(self):
        body = "## High-risk areas\n\n- Nonce handling in `auth/**`\n"
        passed, msg = self._check(self._skill({"subject": "Auth"}, body=body))
        assert passed is False
        assert "review_owner_group is required" in msg

    def test_rule_is_registered(self):
        rules = {r["id"]: r for r in lint.load_rules(Path("."))}
        assert rules["subject-reviewer-required-fields"]["severity"] == "error"
        assert "subject_reviewer_required_fields" in lint.CHECKS
