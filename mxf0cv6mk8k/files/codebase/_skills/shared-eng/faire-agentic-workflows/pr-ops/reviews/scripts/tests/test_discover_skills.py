"""
test_discover_skills.py — pytest tests for discover_skills.py.

Covers always-on skills, file glob triggers, content regex triggers, exclusion of skills
without matching triggers, malformed frontmatter handling, multiple paths under
`.agents/skills/`, and deduplication when always_review overlaps with file triggers.
"""

from __future__ import annotations

import io
import json
import textwrap
from pathlib import Path
from unittest.mock import patch

import discover_skills
import pytest


def _write_skill(path: Path, body: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(textwrap.dedent(body).lstrip(), encoding="utf-8")


def _run_cli(
    tmp_path: Path,
    repo: Path,
    changed_lines: list[str],
    diff_text: str,
) -> tuple[int, dict]:
    repo.mkdir(parents=True, exist_ok=True)
    changed = tmp_path / "changed.txt"
    changed.write_text("\n".join(changed_lines) + "\n", encoding="utf-8")
    diff_file = tmp_path / "diff.txt"
    diff_file.write_text(diff_text, encoding="utf-8")
    argv = [
        "discover_skills.py",
        "--changed-files",
        str(changed),
        "--diff",
        str(diff_file),
        "--repo-dir",
        str(repo),
    ]
    buf = io.StringIO()
    with patch("sys.argv", argv), patch("sys.stdout", buf):
        code = discover_skills.main()
    data = json.loads(buf.getvalue())
    return code, data


def test_always_review_included(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "always-skill" / "SKILL.md",
        """
        ---
        name: always-skill
        description: Runs every time
        always_review: true
        review_model: claude-3-5-sonnet
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    skills = data["selected_skills"]
    assert len(skills) == 1
    assert skills[0]["id"] == "always-skill"
    assert skills[0]["triggered_by"] == ["always_review"]
    assert skills[0]["review_model"] == "claude-3-5-sonnet"


def test_file_glob_trigger_matches_full_path(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "py-skill" / "SKILL.md",
        """
        ---
        name: py-skill
        description: Python files
        file_review_triggers:
          - "src/**/*.py"
        ---
        """,
    )
    code, data = _run_cli(
        tmp_path,
        repo,
        ["src/pkg/mod.py"],
        "",
    )
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == {"py-skill"}
    skill = data["selected_skills"][0]
    assert skill["triggered_by"] == ["file:src/**/*.py"]


@pytest.mark.parametrize(
    "changed_path, should_match",
    [
        # `src/**/*.py` should match files at any depth under src/
        ("src/main.py", True),
        ("src/a/main.py", True),
        ("src/a/b/c/deep.py", True),
        ("src/other.js", False),
        ("other/main.py", False),
    ],
)
def test_globstar_matches_any_depth(
    tmp_path: Path, changed_path: str, should_match: bool
) -> None:
    """`src/**/*.py` must match 0, 1, and many directories between `src/` and the file."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "py-any-depth" / "SKILL.md",
        """
        ---
        name: py-any-depth
        file_review_triggers:
          - "src/**/*.py"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [changed_path], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == ({"py-any-depth"} if should_match else set())


@pytest.mark.parametrize(
    "changed_path, should_match",
    [
        # Single `*` is a single path segment (gitignore semantics, not fnmatch).
        ("src/main.py", True),
        ("src/a/b.py", False),
    ],
)
def test_single_star_is_single_segment(
    tmp_path: Path, changed_path: str, should_match: bool
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "src-py" / "SKILL.md",
        """
        ---
        name: src-py
        file_review_triggers:
          - "src/*.py"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [changed_path], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == ({"src-py"} if should_match else set())


@pytest.mark.parametrize(
    "changed_path, should_match",
    [
        ("src/a.py", True),
        ("src/ab.py", False),
        ("src/.py", False),
        ("src/a/b.py", False),
    ],
)
def test_question_mark_matches_one_non_slash_character(
    tmp_path: Path, changed_path: str, should_match: bool
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "one-char" / "SKILL.md",
        """
        ---
        name: one-char
        file_review_triggers:
          - "src/?.py"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [changed_path], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == ({"one-char"} if should_match else set())


def test_file_globs_are_case_sensitive(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "case-sensitive" / "SKILL.md",
        """
        ---
        name: case-sensitive
        file_review_triggers:
          - "src/*.py"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, ["SRC/main.py"], "")
    assert code == 0
    assert data["selected_skills"] == []


def test_literal_dot_is_not_wildcard(tmp_path: Path) -> None:
    """Glob special characters should only be `*`, `?`, `**`; others (`.`) are literal."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "dotfile" / "SKILL.md",
        """
        ---
        name: dotfile
        file_review_triggers:
          - ".env"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, ["axenv"], "")
    assert code == 0
    assert data["selected_skills"] == []


@pytest.mark.parametrize(
    "changed_path, should_match",
    [
        ("web/src/app.ts", True),
        ("dev-portal/src/app.ts", False),
        ("autobots/src/app.ts", False),
    ],
)
def test_extglob_negation_excludes_named_segments(
    tmp_path: Path, changed_path: str, should_match: bool
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "non-internal-apps" / "SKILL.md",
        """
        ---
        name: non-internal-apps
        file_review_triggers:
          - "!(dev-portal|autobots)/**/*.ts"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [changed_path], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == ({"non-internal-apps"} if should_match else set())


@pytest.mark.parametrize(
    "changed_path, should_match",
    [
        ("src/app.ts", True),
        ("src/app.tsx", True),
        ("src/app.js", False),
    ],
)
def test_brace_expansion_matches_alternative_extensions(
    tmp_path: Path, changed_path: str, should_match: bool
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "typescript" / "SKILL.md",
        """
        ---
        name: typescript
        file_review_triggers:
          - "src/**/*.{ts,tsx}"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [changed_path], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == ({"typescript"} if should_match else set())


def test_root_star_still_matches_dotfiles(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "root-files" / "SKILL.md",
        """
        ---
        name: root-files
        file_review_triggers:
          - "*"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [".env"], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["root-files"]


def test_invalid_file_glob_skipped_other_still_matches(
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "partial-glob" / "SKILL.md",
        """
        ---
        name: partial-glob
        file_review_triggers:
          - "{1..1001}"
          - "*.py"
        ---
        """,
    )

    with caplog.at_level("WARNING"):
        code, data = _run_cli(tmp_path, repo, ["script.py"], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["partial-glob"]
    assert "file:*.py" in data["selected_skills"][0]["triggered_by"]
    assert any("Skipping invalid file glob" in r.message for r in caplog.records)


def test_content_regex_trigger(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "secret-skill" / "SKILL.md",
        r"""
        ---
        name: secret-skill
        description: Secrets in diff
        content_review_triggers:
          - 'SECRET_KEY\s*='
        ---
        """,
    )
    diff = "@@\n+SECRET_KEY = 'oops'\n"
    code, data = _run_cli(tmp_path, repo, [], diff)
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["secret-skill"]
    assert data["selected_skills"][0]["triggered_by"] == [r"content:SECRET_KEY\s*="]


def test_skill_without_triggers_excluded(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "plain" / "SKILL.md",
        """
        ---
        name: plain-skill
        description: No review triggers configured
        ---
        # Body
        """,
    )
    code, data = _run_cli(
        tmp_path,
        repo,
        ["README.md"],
        "no match here",
    )
    assert code == 0
    assert data["selected_skills"] == []


def test_malformed_yaml_skipped_with_warning(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "bad" / "SKILL.md",
        """
        ---
        bad: [unclosed list
        ---
        """,
    )
    _write_skill(
        repo / ".agents" / "skills" / "good" / "SKILL.md",
        """
        ---
        name: good-skill
        always_review: true
        ---
        """,
    )
    with caplog.at_level("WARNING"):
        code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["good-skill"]
    assert any("malformed YAML" in r.message for r in caplog.records)


def test_nested_skill_paths_under_agents_skills(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "top-level" / "SKILL.md",
        """
        ---
        name: top-level
        always_review: true
        ---
        """,
    )
    _write_skill(
        repo / ".agents" / "skills" / "nested" / "pkg" / "SKILL.md",
        """
        ---
        name: nested-pkg
        always_review: true
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    ids = {s["id"] for s in data["selected_skills"]}
    assert ids == {"nested-pkg", "top-level"}


def test_merge_always_and_file_trigger_once(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "merged" / "SKILL.md",
        """
        ---
        name: merged-skill
        always_review: true
        file_review_triggers:
          - "*.md"
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, ["README.md"], "")
    assert code == 0
    assert len(data["selected_skills"]) == 1
    skill = data["selected_skills"][0]
    assert skill["id"] == "merged-skill"
    assert skill["triggered_by"] == ["always_review", "file:*.md"]


def test_invalid_content_regex_skipped_other_still_matches(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "partial-regex" / "SKILL.md",
        """
        ---
        name: partial-regex
        content_review_triggers:
          - "("
          - "needle"
        ---
        """,
    )
    with caplog.at_level("WARNING"):
        code, data = _run_cli(tmp_path, repo, [], "prefix needle suffix")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["partial-regex"]
    assert "content:needle" in data["selected_skills"][0]["triggered_by"]
    assert any("Skipping invalid content regex" in r.message for r in caplog.records)


def test_glob_star_star_skill_md_finds_nested_skills(tmp_path: Path) -> None:
    """Regression: discovery uses `.agents/skills/**/SKILL.md` (nested layout)."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "a" / "b" / "c" / "SKILL.md",
        """
        ---
        name: deep-skill
        always_review: true
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["deep-skill"]


def test_out_path_writes_payload_matching_stdout(tmp_path: Path) -> None:
    """`--out-path` persists the same JSON manifest emitted to stdout, so
    downstream ops can consume it via file handoff (the runner cannot pass
    nested structures through `args` due to NativeEnvironment)."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "always-skill" / "SKILL.md",
        """
        ---
        name: always-skill
        always_review: true
        ---
        """,
    )
    changed = tmp_path / "changed.txt"
    changed.write_text("\n", encoding="utf-8")
    diff_file = tmp_path / "diff.txt"
    diff_file.write_text("", encoding="utf-8")
    out_path = tmp_path / "subdir" / "selected_skills_deterministic.json"
    argv = [
        "discover_skills.py",
        "--changed-files",
        str(changed),
        "--diff",
        str(diff_file),
        "--repo-dir",
        str(repo),
        "--out-path",
        str(out_path),
    ]
    buf = io.StringIO()
    with patch("sys.argv", argv), patch("sys.stdout", buf):
        code = discover_skills.main()
    assert code == 0
    stdout_payload = json.loads(buf.getvalue())
    assert out_path.exists()
    on_disk = json.loads(out_path.read_text(encoding="utf-8"))
    assert on_disk == stdout_payload
    assert [s["id"] for s in on_disk["selected_skills"]] == ["always-skill"]


def test_out_path_omitted_does_not_write_file(tmp_path: Path) -> None:
    """When `--out-path` is omitted, no file is created — stdout remains the
    sole channel for backward compatibility."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "always-skill" / "SKILL.md",
        """
        ---
        name: always-skill
        always_review: true
        ---
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["always-skill"]
    # No stray output files in tmp_path beyond what the helper created.
    extras = [
        p
        for p in tmp_path.iterdir()
        if p.is_file() and p.name not in {"changed.txt", "diff.txt"}
    ]
    assert extras == []


def test_review_model_params_stringified_and_emitted(tmp_path: Path) -> None:
    """Frontmatter params reach the manifest as the strings provider
    catalogs advertise ("true", not "True"); numbers stringify too."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "tuned-skill" / "SKILL.md",
        """
        ---
        name: tuned-skill
        description: Runs every time at high effort
        always_review: true
        review_model: grok-4.6
        review_model_params:
          effort: xhigh
          thinking: true
          context: 1
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    skill = data["selected_skills"][0]
    assert skill["review_model"] == "grok-4.6"
    assert skill["review_model_params"] == {
        "effort": "xhigh",
        "thinking": "true",
        "context": "1",
    }


def test_review_model_params_absent_emits_null(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "plain-skill" / "SKILL.md",
        """
        ---
        name: plain-skill
        description: Runs every time
        always_review: true
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["review_model_params"] is None


def test_review_model_params_tagged_scalar_ignored(tmp_path: Path) -> None:
    """yaml.safe_load parses an unquoted ISO date as datetime.date. It must
    drop the mapping, not stringify a non-param value into the manifest."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "date-params-skill" / "SKILL.md",
        """
        ---
        name: date-params-skill
        description: Runs every time
        always_review: true
        review_model_params:
          effort: 2026-08-06
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["review_model_params"] is None


def test_skill_reached_via_directory_symlink_is_discovered(tmp_path: Path) -> None:
    """Faire Review follows install-style symlinks when the target is in-tree."""
    repo = tmp_path / "repo"
    real = repo / "vendored" / "logging-review"
    _write_skill(
        real / "SKILL.md",
        """
        ---
        name: logging-review
        description: Reviews logging design
        always_review: true
        ---
        # Skill
        """,
    )
    skills = repo / ".agents" / "skills"
    skills.mkdir(parents=True)
    (skills / "logging-review").symlink_to(real.resolve())
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["logging-review"]


def test_review_model_params_malformed_ignored(tmp_path: Path) -> None:
    """A non-mapping or a nested value drops the whole field, never a
    partial mapping — half-applied params would be worse than none."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "bad-params-skill" / "SKILL.md",
        """
        ---
        name: bad-params-skill
        description: Runs every time
        always_review: true
        review_model_params:
          effort:
            level: xhigh
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["review_model_params"] is None


def test_product_area_extracted_from_metadata(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "owned-skill" / "SKILL.md",
        """
        ---
        name: owned-skill
        description: Runs every time
        always_review: true
        metadata:
          product_area: SECURITY
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["product_area"] == "SECURITY"


def test_product_area_null_when_metadata_missing(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "unowned-skill" / "SKILL.md",
        """
        ---
        name: unowned-skill
        description: Runs every time
        always_review: true
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["product_area"] is None


def test_top_level_product_area_is_ignored(tmp_path: Path) -> None:
    """Ownership lives under metadata; a top-level field is a Faire Review trigger slot."""
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "misnested-skill" / "SKILL.md",
        """
        ---
        name: misnested-skill
        description: Runs every time
        always_review: true
        product_area: SECURITY
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert data["selected_skills"][0]["product_area"] is None


def _opt_out_skill(repo: Path, value: str) -> None:
    _write_skill(
        repo / ".agents" / "skills" / "opt" / "SKILL.md",
        f"""
        ---
        name: opt
        description: Opt-out test
        always_review: true
        file_review_triggers:
          - "**/*.py"
        use_in_faire_review: {value}
        ---
        # Skill
        """,
    )


def test_use_in_faire_review_false_skips_skill_despite_triggers(
    tmp_path: Path,
) -> None:
    repo = tmp_path / "repo"
    _opt_out_skill(repo, "false")
    code, data = _run_cli(tmp_path, repo, ["a.py"], "")
    assert code == 0
    assert data["selected_skills"] == []


def test_use_in_faire_review_true_is_selected(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _opt_out_skill(repo, "true")
    code, data = _run_cli(tmp_path, repo, ["a.py"], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["opt"]


def test_use_in_faire_review_non_boolean_is_ignored(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _opt_out_skill(repo, '"false"')
    code, data = _run_cli(tmp_path, repo, ["a.py"], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["opt"]


# --- metadata.subject-reviewer block -------------------------------------


def test_subject_reviewer_block_fields_are_read(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "blocky" / "SKILL.md",
        """
        ---
        name: blocky
        description: Uses the subject-reviewer block
        metadata:
          product_area: AI_TOOLS
          subject-reviewer:
            file_review_triggers:
              - "src/**/*.py"
            content_review_triggers:
              - "TODO"
            review_model: block-model
            review_model_params:
              effort: high
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, ["src/a.py"], "+ TODO fix\n")
    assert code == 0
    (skill,) = data["selected_skills"]
    assert skill["id"] == "blocky"
    assert skill["triggered_by"] == ["file:src/**/*.py", "content:TODO"]
    assert skill["review_model"] == "block-model"
    assert skill["review_model_params"] == {"effort": "high"}
    assert skill["product_area"] == "AI_TOOLS"


def test_subject_reviewer_block_always_review(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "always-block" / "SKILL.md",
        """
        ---
        name: always-block
        description: Always via block
        metadata:
          subject-reviewer:
            always_review: true
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["triggered_by"] for s in data["selected_skills"]] == [["always_review"]]


def test_subject_reviewer_block_wins_over_top_level(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "both" / "SKILL.md",
        """
        ---
        name: both
        description: Sets triggers in both places
        file_review_triggers:
          - "legacy/**"
        review_model: legacy-model
        metadata:
          subject-reviewer:
            file_review_triggers:
              - "new/**"
            review_model: block-model
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, ["legacy/a.py"], "")
    assert code == 0
    assert data["selected_skills"] == []

    code, data = _run_cli(tmp_path, repo, ["new/a.py"], "")
    assert code == 0
    (skill,) = data["selected_skills"]
    assert skill["triggered_by"] == ["file:new/**"]
    assert skill["review_model"] == "block-model"


def test_use_in_faire_review_in_block_is_ignored(tmp_path: Path) -> None:
    # use_in_faire_review is top-level only; the block does not opt a skill out.
    repo = tmp_path / "repo"
    _write_skill(
        repo / ".agents" / "skills" / "opt-block" / "SKILL.md",
        """
        ---
        name: opt-block
        description: Sets use_in_faire_review in the block
        metadata:
          subject-reviewer:
            always_review: true
            use_in_faire_review: false
        ---
        # Skill
        """,
    )
    code, data = _run_cli(tmp_path, repo, [], "")
    assert code == 0
    assert [s["id"] for s in data["selected_skills"]] == ["opt-block"]
