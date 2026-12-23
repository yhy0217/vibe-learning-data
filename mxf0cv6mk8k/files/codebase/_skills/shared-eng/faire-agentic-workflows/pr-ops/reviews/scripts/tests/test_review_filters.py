"""Tests for review_filters.py."""

from __future__ import annotations

from pathlib import Path

import pytest
import review_filters


def _make_project(repo: Path, project_dir: str, *, localized: bool) -> None:
    """Create a project directory, optionally with a `lang/` folder."""
    (repo / project_dir).mkdir(parents=True, exist_ok=True)
    if localized:
        (repo / project_dir / "lang").mkdir(parents=True, exist_ok=True)


def test_enabled_filter_keys_truthy_only() -> None:
    keys = review_filters.enabled_filter_keys({"localization": True})
    assert keys == ["localization"]


def test_enabled_filter_keys_falsy_is_ignored() -> None:
    assert review_filters.enabled_filter_keys({"localization": False}) == []


def test_enabled_filter_keys_unknown_key_dropped(
    caplog: pytest.LogCaptureFixture,
) -> None:
    with caplog.at_level("WARNING"):
        keys = review_filters.enabled_filter_keys(
            {"localization": True, "not_a_filter": True}
        )
    assert keys == ["localization"]
    assert any("unknown scope_filter key" in r.message for r in caplog.records)


def test_enabled_filter_keys_none_and_non_mapping() -> None:
    assert review_filters.enabled_filter_keys(None) == []
    assert review_filters.enabled_filter_keys("localization") == []
    assert review_filters.enabled_filter_keys(["localization"]) == []


def test_localized_files_matches_project_with_lang_folder(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=True)
    _make_project(tmp_path, "projects/bar", localized=False)

    matched = review_filters.localized_files(
        [
            "projects/foo/src/a.ts",
            "projects/foo/lang/en.json",
            "projects/bar/src/b.ts",
        ],
        tmp_path,
    )

    assert matched == {"projects/foo/src/a.ts", "projects/foo/lang/en.json"}


def test_localized_files_nested_descendant_is_localized(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=True)

    matched = review_filters.localized_files(
        ["projects/foo/src/deeply/nested/a.ts"], tmp_path
    )

    assert matched == {"projects/foo/src/deeply/nested/a.ts"}


def test_localized_files_repo_root_lang_matches_everything(tmp_path: Path) -> None:
    (tmp_path / "lang").mkdir()

    matched = review_filters.localized_files(["a.ts", "src/b.ts"], tmp_path)

    assert matched == {"a.ts", "src/b.ts"}


def test_localized_files_empty_when_no_lang_folders(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=False)

    matched = review_filters.localized_files(["projects/foo/src/a.ts"], tmp_path)

    assert matched == set()


def test_localized_files_normalizes_backslashes(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=True)

    matched = review_filters.localized_files(["projects\\foo\\src\\a.ts"], tmp_path)

    assert matched == {"projects/foo/src/a.ts"}


def test_enabled_filter_keys_paths() -> None:
    assert review_filters.enabled_filter_keys({"paths": ["**/*.kt"]}) == ["paths"]
    assert review_filters.enabled_filter_keys(
        {"paths": ["**/*.kt"], "localization": True}
    ) == ["localization", "paths"]


@pytest.mark.parametrize(
    "value",
    [[], "**/*.kt", {"glob": "**/*.kt"}, ["**/*.kt", None], ["**/*.kt", "  "], [42]],
)
def test_enabled_filter_keys_malformed_paths_disabled(
    value: object, caplog: pytest.LogCaptureFixture
) -> None:
    """A malformed `paths` leaves the skill unrestricted rather than scoped to nothing."""
    with caplog.at_level("WARNING"):
        keys = review_filters.enabled_filter_keys({"paths": value})
    assert keys == []
    assert any("scope_filter `paths`" in r.message for r in caplog.records)


def test_enabled_filter_keys_all_invalid_globs_disabled(
    caplog: pytest.LogCaptureFixture,
) -> None:
    """Every pattern failing to compile is malformed input, not a scope of zero
    files: enabling the key would make `compute_review_sets` drop the skill."""
    with caplog.at_level("WARNING"):
        keys = review_filters.enabled_filter_keys({"paths": ["{1..1001}"]})
    assert keys == []
    assert any("Skipping invalid glob" in r.message for r in caplog.records)


def test_enabled_filter_keys_one_valid_glob_is_enough() -> None:
    assert review_filters.enabled_filter_keys(
        {"paths": ["{1..1001}", "**/src/test/**/*.kt"]}
    ) == ["paths"]


def test_enabled_filter_keys_valid_glob_matching_nothing_stays_enabled() -> None:
    """A pattern that compiles but matches nothing is a real scope of zero files —
    the skill is legitimately dropped for that PR. Only a pattern that fails to
    compile is malformed input. wcmatch reads a lone `[` as a literal, so it
    compiles and the filter stays enabled."""
    assert review_filters.enabled_filter_keys({"paths": ["["]}) == ["paths"]
    assert review_filters.glob_matched_files(["["], ["a/b/Foo.kt"]) == set()


def test_compute_review_set_unrestricted_when_all_globs_invalid(
    tmp_path: Path,
) -> None:
    assert (
        review_filters.compute_review_set(
            {"paths": ["{1..1001}"]}, ["a/src/test/FooTest.kt"], tmp_path
        )
        is None
    )


def test_glob_matched_files_unions_patterns(tmp_path: Path) -> None:
    files = [
        "backend/backend-orders/src/test/kotlin/OrderServiceTest.kt",
        "backend/backend-orders/src/componentTest/kotlin/OrderTest.kt",
        "backend/backend-orders/src/main/kotlin/OrderService.kt",
        "web/src/components/Cart.test.tsx",
    ]

    matched = review_filters.glob_matched_files(
        ["**/src/test/**/*.kt", "**/src/*Test/**/*.kt"], files
    )

    assert matched == {
        "backend/backend-orders/src/test/kotlin/OrderServiceTest.kt",
        "backend/backend-orders/src/componentTest/kotlin/OrderTest.kt",
    }


def test_glob_matched_files_globstar_matches_repo_root_project(tmp_path: Path) -> None:
    """`**/` matches zero segments, so a root-level project is still in scope."""
    matched = review_filters.glob_matched_files(
        ["**/src/test/**/*.kt"], ["src/test/kotlin/FooTest.kt"]
    )

    assert matched == {"src/test/kotlin/FooTest.kt"}


def test_glob_matched_files_is_path_aware_and_case_sensitive() -> None:
    assert review_filters.glob_matched_files(["*.kt"], ["a/b/Foo.kt"]) == set()
    assert review_filters.glob_matched_files(["**/*.kt"], ["a/b/Foo.kt"]) == {
        "a/b/Foo.kt"
    }
    assert review_filters.glob_matched_files(["**/*.KT"], ["a/b/Foo.kt"]) == set()


def test_glob_matched_files_supports_braces() -> None:
    matched = review_filters.glob_matched_files(
        ["**/src/{test,componentTest}/**/*.kt"],
        ["p/src/test/A.kt", "p/src/componentTest/B.kt", "p/src/main/C.kt"],
    )

    assert matched == {"p/src/test/A.kt", "p/src/componentTest/B.kt"}


def test_glob_matched_files_normalizes_backslashes() -> None:
    matched = review_filters.glob_matched_files(
        ["**/src/test/**/*.kt"], ["p\\src\\test\\kotlin\\FooTest.kt"]
    )

    assert matched == {"p/src/test/kotlin/FooTest.kt"}


def test_glob_matched_files_skips_invalid_glob_and_keeps_rest(
    caplog: pytest.LogCaptureFixture,
) -> None:
    with caplog.at_level("WARNING"):
        matched = review_filters.glob_matched_files(
            ["**/src/test/**/*.kt", "{1..1001}"], ["p/src/test/FooTest.kt", "p/x.kt"]
        )

    assert matched == {"p/src/test/FooTest.kt"}
    assert any("Skipping invalid glob" in r.message for r in caplog.records)


def test_compute_review_set_paths(tmp_path: Path) -> None:
    review_set = review_filters.compute_review_set(
        {"paths": ["**/src/test/**/*.kt"]},
        [
            "backend/backend-orders/src/test/kotlin/OrderServiceTest.kt",
            "backend/backend-orders/src/main/kotlin/OrderService.kt",
        ],
        tmp_path,
    )

    assert review_set == {"backend/backend-orders/src/test/kotlin/OrderServiceTest.kt"}


def test_compute_review_set_intersects_paths_and_localization(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=True)
    _make_project(tmp_path, "projects/bar", localized=False)

    review_set = review_filters.compute_review_set(
        {"paths": ["**/src/test/**/*.kt"], "localization": True},
        [
            "projects/foo/src/test/kotlin/FooTest.kt",
            "projects/foo/src/main/kotlin/Foo.kt",
            "projects/bar/src/test/kotlin/BarTest.kt",
        ],
        tmp_path,
    )

    assert review_set == {"projects/foo/src/test/kotlin/FooTest.kt"}


def test_compute_review_set_unrestricted_when_paths_malformed(tmp_path: Path) -> None:
    assert (
        review_filters.compute_review_set({"paths": "**/*.kt"}, ["a/b.kt"], tmp_path)
        is None
    )


def test_compute_review_set_none_when_no_active_filter(tmp_path: Path) -> None:
    assert review_filters.compute_review_set(None, ["a.ts"], tmp_path) is None
    assert (
        review_filters.compute_review_set({"localization": False}, ["a.ts"], tmp_path)
        is None
    )


def test_compute_review_set_localization(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/foo", localized=True)
    _make_project(tmp_path, "projects/bar", localized=False)

    review_set = review_filters.compute_review_set(
        {"localization": True},
        ["projects/foo/src/a.ts", "projects/bar/src/b.ts"],
        tmp_path,
    )

    assert review_set == {"projects/foo/src/a.ts"}


def test_compute_review_set_empty_when_no_match(tmp_path: Path) -> None:
    _make_project(tmp_path, "projects/bar", localized=False)

    review_set = review_filters.compute_review_set(
        {"localization": True}, ["projects/bar/src/b.ts"], tmp_path
    )

    assert review_set == set()
