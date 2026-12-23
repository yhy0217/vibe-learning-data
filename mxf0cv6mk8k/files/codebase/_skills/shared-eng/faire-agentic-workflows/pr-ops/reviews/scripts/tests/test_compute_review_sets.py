"""Tests for compute_review_sets.py."""

from __future__ import annotations

import io
import json
import textwrap
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import compute_review_sets


def _write_skill(repo: Path, rel_dir: str, name: str, frontmatter: str) -> Path:
    """Write a SKILL.md under the repo and return its absolute path."""
    skill_dir = repo / ".agents" / "skills" / rel_dir
    skill_dir.mkdir(parents=True, exist_ok=True)
    path = skill_dir / "SKILL.md"
    path.write_text(textwrap.dedent(frontmatter).lstrip(), encoding="utf-8")
    return path


def _localized_project(repo: Path, project_dir: str) -> None:
    (repo / project_dir / "lang").mkdir(parents=True, exist_ok=True)


def _write_merged(tmp_path: Path, skills: list[dict[str, Any]]) -> Path:
    path = tmp_path / "selected_skills_merged.json"
    path.write_text(json.dumps({"merged_skills": skills}), encoding="utf-8")
    return path


def _write_reviewable(tmp_path: Path, files: list[str]) -> Path:
    path = tmp_path / "reviewable_files.txt"
    body = "\n".join(files)
    path.write_text(body + "\n" if body else "", encoding="utf-8")
    return path


def _run(
    repo: Path,
    merged_path: Path,
    reviewable_path: Path,
) -> tuple[int, dict[str, Any], dict[str, Any]]:
    out_path = repo / "out" / "augmented.json"
    review_sets_path = repo / "out" / "review_sets.json"
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = compute_review_sets.main(
            [
                "--merged-skills",
                str(merged_path),
                "--reviewable-files",
                str(reviewable_path),
                "--repo-dir",
                str(repo),
                "--out-path",
                str(out_path),
                "--review-sets-out",
                str(review_sets_path),
            ]
        )
    stdout_payload = json.loads(buf.getvalue()) if rc == 0 else {}
    review_sets = (
        json.loads(review_sets_path.read_text()) if review_sets_path.exists() else {}
    )
    return rc, stdout_payload, review_sets


_LOCALIZATION_SKILL = """
    ---
    name: review-localization
    description: Localization review
    scope_filter:
      localization: true
    ---
    # Skill
    """

_GLOB_SKILL = """
    ---
    name: review-tests
    description: Test-conventions review
    scope_filter:
      paths:
        - "**/src/test/**/*.kt"
        - "**/src/*Test/**/*.kt"
    ---
    # Skill
    """

_PLAIN_SKILL = """
    ---
    name: review-logic
    description: Logic review
    always_review: true
    ---
    # Skill
    """

_SUMMARY_SKILL = """
    ---
    name: review-summary
    description: Summary-enabled review
    always_review: true
    include_summary: true
    ---
    # Skill
    """


def test_include_summary_flag_propagates_to_augmented_entry(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    summary_path = _write_skill(repo, "summary", "review-summary", _SUMMARY_SKILL)
    plain_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"id": "review-summary", "path": str(summary_path)},
            {"id": "review-logic", "path": str(plain_path)},
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    by_id = {s["id"]: s for s in payload["merged_skills"]}
    assert by_id["review-summary"]["include_summary"] is True
    # Skills without the flag default to False so they are never prompted for a
    # summary.
    assert by_id["review-logic"]["include_summary"] is False


def test_hidden_flag_propagates_to_augmented_entry(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    quiet_body = """
    ---
    name: review-quiet
    description: Summary kept off the PR
    always_review: true
    include_summary: true
    hidden: true
    ---
    # Skill
    """
    quiet_path = _write_skill(repo, "quiet", "review-quiet", quiet_body)
    plain_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"id": "review-quiet", "path": str(quiet_path)},
            {"id": "review-logic", "path": str(plain_path)},
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    by_id = {s["id"]: s for s in payload["merged_skills"]}
    assert by_id["review-quiet"]["hidden"] is True
    assert by_id["review-logic"]["hidden"] is False


def test_include_summary_string_false_does_not_enable_summary(tmp_path: Path) -> None:
    """YAML string 'false' must not be truthy (matches always_review's `is True`)."""
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_body = """
    ---
    name: review-string-false
    description: Mistyped boolean
    always_review: true
    include_summary: "false"
    ---
    # Skill
    """
    skill_path = _write_skill(repo, "string-false", "review-string-false", skill_body)
    merged = _write_merged(
        tmp_path, [{"id": "review-string-false", "path": str(skill_path)}]
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_skills"][0]["include_summary"] is False


def test_unscoped_skill_is_unrestricted(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(tmp_path, [{"id": "review-logic", "path": str(skill_path)}])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 1
    assert payload["scoped_count"] == 0
    assert payload["skipped_count"] == 0
    entry = payload["merged_skills"][0]
    assert entry["scope_filter"] is None
    assert entry["review_set"] is None
    # Unscoped skills never appear in the review-sets artifact.
    assert review_sets == {"skills": {}}


def test_scoped_skill_keeps_matching_files(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    _localized_project(repo, "projects/foo")
    skill_path = _write_skill(
        repo, "localization", "review-localization", _LOCALIZATION_SKILL
    )
    merged = _write_merged(
        tmp_path, [{"id": "review-localization", "path": str(skill_path)}]
    )
    reviewable = _write_reviewable(
        tmp_path, ["projects/foo/src/a.ts", "projects/bar/src/b.ts"]
    )

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["scoped_count"] == 1
    assert payload["skipped_count"] == 0
    entry = payload["merged_skills"][0]
    assert entry["scope_filter"] == {"localization": True}
    assert entry["review_set"] == ["projects/foo/src/a.ts"]
    assert review_sets["skills"]["review-localization"] == {
        "filters": ["localization"],
        "files": ["projects/foo/src/a.ts"],
    }


def test_glob_scoped_skill_echoes_patterns_and_keeps_matches(tmp_path: Path) -> None:
    """A `paths`-scoped skill keeps only glob matches, and the prompt-facing
    `scope_filter` echo carries the patterns themselves, not a bare `true`."""
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "tests", "review-tests", _GLOB_SKILL)
    merged = _write_merged(tmp_path, [{"id": "review-tests", "path": str(skill_path)}])
    reviewable = _write_reviewable(
        tmp_path,
        [
            "backend/backend-orders/src/test/kotlin/OrderTest.kt",
            "backend/backend-orders/src/componentTest/kotlin/OrderFlowTest.kt",
            "backend/backend-orders/src/main/kotlin/OrderService.kt",
            "backend/backend-orders/src/test/resources/order.json",
        ],
    )

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["scoped_count"] == 1
    entry = payload["merged_skills"][0]
    assert entry["scope_filter"] == {
        "paths": ["**/src/test/**/*.kt", "**/src/*Test/**/*.kt"]
    }
    assert entry["review_set"] == [
        "backend/backend-orders/src/componentTest/kotlin/OrderFlowTest.kt",
        "backend/backend-orders/src/test/kotlin/OrderTest.kt",
    ]
    assert review_sets["skills"]["review-tests"]["filters"] == ["paths"]


def test_glob_scoped_skill_dropped_when_no_match(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "tests", "review-tests", _GLOB_SKILL)
    merged = _write_merged(tmp_path, [{"id": "review-tests", "path": str(skill_path)}])
    reviewable = _write_reviewable(
        tmp_path, ["backend/backend-orders/src/main/kotlin/OrderService.kt"]
    )

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 0
    assert payload["skipped_count"] == 1
    assert review_sets == {"skills": {}}


def test_review_sets_keyed_by_sanitized_findings_stem(tmp_path: Path) -> None:
    """A `/` in the skill id is sanitized to `_` so the key matches the
    `findings/<stem>.json` filename merge_findings enforces against."""
    repo = tmp_path / "repo"
    repo.mkdir()
    _localized_project(repo, "projects/foo")
    skill_path = _write_skill(
        repo, "localization", "review/localization", _LOCALIZATION_SKILL
    )
    merged = _write_merged(
        tmp_path, [{"id": "review/localization", "path": str(skill_path)}]
    )
    reviewable = _write_reviewable(tmp_path, ["projects/foo/src/a.ts"])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    # Manifest key is sanitized; the augmented entry keeps the real id.
    assert "review_localization" in review_sets["skills"]
    assert "review/localization" not in review_sets["skills"]
    assert payload["merged_skills"][0]["id"] == "review/localization"


def test_scoped_skill_with_no_matches_is_dropped(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    # No localized project exists, so the localization filter matches nothing.
    skill_path = _write_skill(
        repo, "localization", "review-localization", _LOCALIZATION_SKILL
    )
    merged = _write_merged(
        tmp_path, [{"id": "review-localization", "path": str(skill_path)}]
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 0
    assert payload["scoped_count"] == 0
    assert payload["skipped_count"] == 1
    assert payload["merged_skills"] == []
    assert review_sets == {"skills": {}}


def test_mixed_skills_drop_only_unmatched_scoped(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    # Localized project absent → localization skill drops; logic skill survives.
    loc_path = _write_skill(
        repo, "localization", "review-localization", _LOCALIZATION_SKILL
    )
    logic_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"id": "review-localization", "path": str(loc_path)},
            {"id": "review-logic", "path": str(logic_path), "review_model": "gpt-5.5"},
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 1
    surviving = payload["merged_skills"]
    assert [s["id"] for s in surviving] == ["review-logic"]
    # Preserves pre-existing fields on the surviving entry.
    assert surviving[0]["review_model"] == "gpt-5.5"


def test_preserves_original_fields_on_scoped_entry(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    _localized_project(repo, "projects/foo")
    skill_path = _write_skill(
        repo, "localization", "review-localization", _LOCALIZATION_SKILL
    )
    merged = _write_merged(
        tmp_path,
        [
            {
                "id": "review-localization",
                "path": str(skill_path),
                "review_model": "gpt-5.5",
                "triggered_by": ["file:**/*.tsx"],
            }
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["projects/foo/a.tsx"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    entry = payload["merged_skills"][0]
    assert entry["review_model"] == "gpt-5.5"
    assert entry["triggered_by"] == ["file:**/*.tsx"]


def test_unreadable_frontmatter_is_dropped(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    # Point at a path with no SKILL.md: we cannot tell whether the skill opted
    # out of Faire Review, so it is dropped rather than run.
    merged = _write_merged(
        tmp_path,
        [{"id": "ghost", "path": str(repo / ".agents/skills/ghost/SKILL.md")}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 0
    assert payload["merged_skills"] == []
    assert payload["skipped_count"] == 1
    assert review_sets == {"skills": {}}


def test_malformed_yaml_frontmatter_is_dropped(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    path = _write_skill(
        repo, "bad", "bad", "---\nname: bad\nalways_review: [unclosed\n---\nbody\n"
    )
    merged = _write_merged(tmp_path, [{"id": "bad", "path": str(path)}])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_skills"] == []


def _opt_skill(value: str) -> str:
    return f"""
    ---
    name: opt
    description: Opt-out test
    always_review: true
    use_in_faire_review: {value}
    ---
    # Skill
    """


def test_use_in_faire_review_false_drops_skill_even_if_always_review(
    tmp_path: Path,
) -> None:
    repo = tmp_path / "repo"
    path = _write_skill(repo, "opt", "opt", _opt_skill("false"))
    keep = _write_skill(repo, "keep", "keep", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [{"id": "opt", "path": str(path)}, {"id": "keep", "path": str(keep)}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert [s["id"] for s in payload["merged_skills"]] == ["keep"]
    assert payload["skipped_count"] == 1


def test_use_in_faire_review_true_or_absent_keeps_skill(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    explicit = _write_skill(repo, "opt", "opt", _opt_skill("true"))
    absent = _write_skill(repo, "keep", "keep", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [{"id": "opt", "path": str(explicit)}, {"id": "keep", "path": str(absent)}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert [s["id"] for s in payload["merged_skills"]] == ["opt", "keep"]


def test_use_in_faire_review_non_boolean_is_ignored(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    path = _write_skill(repo, "opt", "opt", _opt_skill('"false"'))
    merged = _write_merged(tmp_path, [{"id": "opt", "path": str(path)}])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert [s["id"] for s in payload["merged_skills"]] == ["opt"]


def test_entries_missing_id_or_path_are_skipped(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"path": str(skill_path)},  # missing id
            {"id": "review-logic", "path": str(skill_path)},
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert [s["id"] for s in payload["merged_skills"]] == ["review-logic"]


def test_no_skills_selected(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    merged = _write_merged(tmp_path, [])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_count"] == 0
    assert payload["merged_skills"] == []
    assert review_sets == {"skills": {}}


def test_no_reviewable_files_drops_every_skill(tmp_path: Path) -> None:
    """An empty window (restack, downstack merge) or a generated-only change
    leaves nothing to review, so unrestricted skills are dropped too."""
    repo = tmp_path / "repo"
    repo.mkdir()
    plain = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    summary = _write_skill(repo, "summary", "review-summary", _SUMMARY_SKILL)
    scoped = _write_skill(repo, "tests", "review-tests", _GLOB_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"id": "review-logic", "path": str(plain)},
            {"id": "review-summary", "path": str(summary)},
            {"id": "review-tests", "path": str(scoped)},
        ],
    )
    reviewable = _write_reviewable(tmp_path, [])

    rc, payload, review_sets = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_skills"] == []
    assert payload["merged_count"] == 0
    assert payload["scoped_count"] == 0
    assert payload["skipped_count"] == 3
    assert review_sets == {"skills": {}}


def test_invalid_json_merged_skills_returns_error(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    merged = tmp_path / "selected_skills_merged.json"
    merged.write_text("{ not json", encoding="utf-8")
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, _, _ = _run(repo, merged, reviewable)

    assert rc == 1


def test_missing_repo_dir_returns_error(tmp_path: Path) -> None:
    merged = _write_merged(tmp_path, [])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])
    out_path = tmp_path / "augmented.json"
    review_sets_path = tmp_path / "review_sets.json"

    rc = compute_review_sets.main(
        [
            "--merged-skills",
            str(merged),
            "--reviewable-files",
            str(reviewable),
            "--repo-dir",
            str(tmp_path / "does-not-exist"),
            "--out-path",
            str(out_path),
            "--review-sets-out",
            str(review_sets_path),
        ]
    )

    assert rc == 1


def test_product_area_propagates_from_skill_frontmatter(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_body = """
    ---
    name: review-logic
    description: Logic review
    always_review: true
    metadata:
      product_area: AI_TOOLS
    ---
    # Skill
    """
    skill_path = _write_skill(repo, "logic", "review-logic", skill_body)
    merged = _write_merged(
        tmp_path,
        [{"id": "review-logic", "path": str(skill_path), "product_area": "STALE"}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_skills"][0]["product_area"] == "AI_TOOLS"


def test_product_area_null_when_metadata_missing(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {
                "id": "review-logic",
                "path": str(skill_path),
                "product_area": "HALLUCINATED",
            }
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    # SKILL.md is the source of truth: a dynamic/LLM-authored value is wiped.
    assert payload["merged_skills"][0]["product_area"] is None


def test_subject_and_review_owner_group_propagate_from_block(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_body = """
    ---
    name: tests-review
    description: Tests review
    metadata:
      product_area: AI_TOOLS
      subject-reviewer:
        always_review: true
        subject: Tests
        review_owner_group: "@Faire/android-quality"
    ---
    # Skill
    """
    skill_path = _write_skill(repo, "tests", "tests-review", skill_body)
    merged = _write_merged(
        tmp_path,
        [{"id": "tests-review", "path": str(skill_path), "subject": "STALE"}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    entry = payload["merged_skills"][0]
    assert entry["subject"] == "Tests"
    assert entry["review_owner_group"] == "@Faire/android-quality"


def test_subject_and_review_owner_group_null_when_unset(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    skill_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [{"id": "review-logic", "path": str(skill_path), "subject": "HALLUCINATED"}],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    # SKILL.md is the source of truth: a picker-authored value is wiped.
    assert payload["merged_skills"][0]["subject"] is None
    assert payload["merged_skills"][0]["review_owner_group"] is None


def test_enforcement_propagates_from_block(tmp_path: Path) -> None:
    """`shadow` is stamped from SKILL.md and also hides the skill's summary; a
    skill without the field is `gate`, and the picker's value is ignored."""
    repo = tmp_path / "repo"
    repo.mkdir()
    shadow_body = """
    ---
    name: review-shadow
    description: Shadow reviewer
    metadata:
      product_area: AI_TOOLS
      subject-reviewer:
        always_review: true
        include_summary: true
        enforcement: shadow
    ---
    # Skill
    """
    gate_body = """
    ---
    name: review-gate
    description: Gate reviewer
    metadata:
      product_area: AI_TOOLS
      subject-reviewer:
        always_review: true
        enforcement: gate
    ---
    # Skill
    """
    shadow_path = _write_skill(repo, "shadow", "review-shadow", shadow_body)
    gate_path = _write_skill(repo, "gate", "review-gate", gate_body)
    plain_path = _write_skill(repo, "logic", "review-logic", _PLAIN_SKILL)
    merged = _write_merged(
        tmp_path,
        [
            {"id": "review-shadow", "path": str(shadow_path)},
            {"id": "review-gate", "path": str(gate_path), "enforcement": "shadow"},
            {"id": "review-logic", "path": str(plain_path), "enforcement": "shadow"},
        ],
    )
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    by_id = {s["id"]: s for s in payload["merged_skills"]}
    assert by_id["review-shadow"]["enforcement"] == "shadow"
    assert by_id["review-shadow"]["hidden"] is True
    assert by_id["review-gate"]["enforcement"] == "gate"
    assert by_id["review-gate"]["hidden"] is False
    assert by_id["review-logic"]["enforcement"] == "gate"
    assert by_id["review-logic"]["hidden"] is False


def test_invalid_enforcement_is_gate(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    body = """
    ---
    name: review-typo
    description: Typo
    metadata:
      subject-reviewer:
        always_review: true
        enforcement: advisory
    ---
    # Skill
    """
    path = _write_skill(repo, "typo", "review-typo", body)
    merged = _write_merged(tmp_path, [{"id": "review-typo", "path": str(path)}])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    assert payload["merged_skills"][0]["enforcement"] == "gate"


def test_subject_reviewer_block_flags_and_scope_filter(tmp_path: Path) -> None:
    """Fields under `metadata.subject-reviewer` win over the legacy top level."""
    repo = tmp_path / "repo"
    repo.mkdir()
    body = """
    ---
    name: review-block
    description: Uses the subject-reviewer block
    include_summary: false
    scope_filter:
      paths:
        - "legacy/**"
    metadata:
      subject-reviewer:
        always_review: true
        include_summary: true
        scope_filter:
          paths:
            - "src/**"
    ---
    # Skill
    """
    skill_path = _write_skill(repo, "block", "review-block", body)
    merged = _write_merged(tmp_path, [{"id": "review-block", "path": str(skill_path)}])
    reviewable = _write_reviewable(tmp_path, ["src/a.ts", "legacy/b.ts"])

    rc, payload, _ = _run(repo, merged, reviewable)

    assert rc == 0
    (entry,) = payload["merged_skills"]
    assert entry["include_summary"] is True
    assert entry["scope_filter"] == {"paths": ["src/**"]}
    assert entry["review_set"] == ["src/a.ts"]
