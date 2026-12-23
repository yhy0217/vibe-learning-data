"""Tests for the discovery helpers in _discover_lib.py."""

from __future__ import annotations

from datetime import date

import pytest
from _discover_lib import (
    code_pointer_prefixes,
    collect_linked_pr_urls,
    compute_repo_authors_window,
    compute_window_iso_date,
    dedupe_against_state,
    is_automated_pr,
    keyword_match,
    name_matches_spec,
    partition_specs,
    path_overlaps,
    repos_from_handoff,
)


def _handoff_fixture() -> dict:
    return {
        "spec_id": "20260415-false-oos-nudge",
        "feature": "False OOS nudge",
        "tasks": {
            "P1.DB.1": {
                "title": "Create false_oos exclusion table",
                "repo": "git@github.com:Faire/backend.git",
                "code_pointers": [
                    {
                        "action": "CREATE",
                        "target": "catalogs/src/main/resources/db/migration/v1__false_oos.sql",
                        "note": None,
                    }
                ],
            },
            "P2.FE.1": {
                "title": "Render false OOS banner",
                "repo": "git@github.com:Faire/frontend.git",
                "code_pointers": [
                    {
                        "action": "MODIFY",
                        "target": "packages/brand-portal/src/views/products/",
                        "note": None,
                    },
                    {
                        "action": "CALL",
                        "target": "generateWebApiAll script",
                        "note": "identifier-shaped, must be dropped",
                    },
                ],
            },
        },
    }


class TestReposFromHandoff:
    def test_extracts_unique_short_names(self) -> None:
        repos = repos_from_handoff(_handoff_fixture())
        assert repos == ["backend", "frontend"]

    def test_handles_https_url(self) -> None:
        handoff = {
            "tasks": {
                "P1.X.1": {
                    "repo": "https://github.com/Faire/web-platform.git",
                    "code_pointers": [],
                }
            }
        }
        assert repos_from_handoff(handoff) == ["web-platform"]

    def test_empty_when_no_tasks(self) -> None:
        assert repos_from_handoff({}) == []
        assert repos_from_handoff({"tasks": {}}) == []


class TestCodePointerPrefixes:
    def test_drops_identifier_targets(self) -> None:
        prefixes = code_pointer_prefixes(_handoff_fixture())
        assert "generateWebApiAll script" not in prefixes
        assert any(p.startswith("packages/brand-portal/") for p in prefixes)
        assert any(p.endswith("v1__false_oos.sql") for p in prefixes)


class TestPathOverlaps:
    def test_directory_prefix_match(self) -> None:
        prefixes = ["packages/brand-portal/src/views/products/"]
        files = ["packages/brand-portal/src/views/products/Page.tsx"]
        assert path_overlaps(files, prefixes) == prefixes

    def test_file_shaped_prefix_matches_sibling_file_in_dir(self) -> None:
        prefixes = ["catalogs/src/main/Foo.kt"]
        files = ["catalogs/src/main/Bar.kt"]
        assert path_overlaps(files, prefixes) == prefixes

    def test_no_match_when_outside_prefix(self) -> None:
        prefixes = ["packages/brand-portal/src/views/products/"]
        files = ["packages/buyer-portal/src/views/Home.tsx"]
        assert path_overlaps(files, prefixes) == []

    def test_exact_path_match(self) -> None:
        prefixes = ["catalogs/migrations/v1.sql"]
        files = ["catalogs/migrations/v1.sql"]
        assert path_overlaps(files, prefixes) == prefixes


class TestKeywordMatch:
    def test_case_insensitive_substring(self) -> None:
        matched = keyword_match(
            "Implements False OOS exclusion logic",
            spec_name="False OOS nudge",
            task_titles=["Create false_oos exclusion table"],
        )
        assert "false" in matched
        assert "exclusion" in matched

    def test_skips_short_and_stopwords(self) -> None:
        matched = keyword_match(
            "Add the new task for spec",
            spec_name="API spec",
            task_titles=["Add task"],
        )
        # "add", "the", "new", "task", "spec", "for", "api" are all stopwords
        # or sub-4-char tokens; nothing should match.
        assert matched == []

    def test_empty_haystack(self) -> None:
        assert keyword_match("", spec_name="anything", task_titles=["whatever"]) == []


class TestIsAutomatedPr:
    @pytest.mark.parametrize(
        "title",
        [
            "chore: bump @types/node from 18 to 20",
            "Bump lodash to 4.17.21",
            "chore(deps): update jest",
            "Renovate: dependency upgrade",
        ],
    )
    def test_skips_known_automated(self, title: str) -> None:
        assert is_automated_pr(title, "")

    def test_keeps_real_pr(self) -> None:
        assert not is_automated_pr(
            "Add false OOS nudge banner", "Implements the visual nudge per spec."
        )


class TestDedupeAgainstState:
    def test_drops_already_linked_url(self) -> None:
        state = {
            "tasks": {
                "P1.DB.1": {"pr_urls": ["https://github.com/Faire/backend/pull/1"]},
                "P1.FE.1": {"pr_urls": []},
            }
        }
        prs = [
            {"pr_url": "https://github.com/Faire/backend/pull/1"},
            {"pr_url": "https://github.com/Faire/backend/pull/2"},
        ]
        kept, skipped = dedupe_against_state(prs, state)
        assert [p["pr_url"] for p in kept] == [
            "https://github.com/Faire/backend/pull/2"
        ]
        assert skipped == ["https://github.com/Faire/backend/pull/1"]

    def test_handles_empty_state(self) -> None:
        prs = [{"pr_url": "https://github.com/Faire/backend/pull/9"}]
        kept, skipped = dedupe_against_state(prs, {})
        assert kept == prs
        assert skipped == []


class TestCollectLinkedPrUrls:
    def test_handles_missing_pr_urls(self) -> None:
        state = {
            "tasks": {
                "P1.DB.1": {"status": "completed"},
                "P1.FE.1": {"pr_urls": ["a", "b"]},
            }
        }
        assert collect_linked_pr_urls(state) == {"a", "b"}


class TestComputeWindow:
    def test_iso_date_subtraction(self) -> None:
        assert compute_window_iso_date(days=14, today=date(2026, 4, 26)) == "2026-04-12"

    def test_rejects_zero_or_negative(self) -> None:
        with pytest.raises(ValueError):
            compute_window_iso_date(days=0)
        with pytest.raises(ValueError):
            compute_window_iso_date(days=-3)

    def test_repo_authors_pairs(self) -> None:
        plan = compute_repo_authors_window(
            repos=["backend", "frontend"],
            authors=["dmamujee", "quinn"],
            days=14,
            today=date(2026, 4, 26),
        )
        assert plan["since"] == "2026-04-12"
        assert plan["repos"] == ["backend", "frontend"]
        assert plan["authors"] == ["dmamujee", "quinn"]
        assert plan["pairs"] == [
            ("dmamujee", "backend"),
            ("dmamujee", "frontend"),
            ("quinn", "backend"),
            ("quinn", "frontend"),
        ]

    def test_filters_empty_inputs(self) -> None:
        plan = compute_repo_authors_window(
            repos=["", "backend"],
            authors=[None, "dmamujee", ""],  # type: ignore[list-item]
            days=7,
            today=date(2026, 4, 26),
        )
        assert plan["repos"] == ["backend"]
        assert plan["authors"] == ["dmamujee"]
        assert plan["pairs"] == [("dmamujee", "backend")]


class TestNameMatchesSpec:
    def test_substring_match(self) -> None:
        assert name_matches_spec("false-oos", "20260415-false-oos-nudge")

    def test_case_insensitive(self) -> None:
        assert name_matches_spec("FALSE-OOS", "20260415-false-oos-nudge")
        assert name_matches_spec("false-oos", "20260415-FALSE-OOS-NUDGE")

    def test_full_spec_id(self) -> None:
        assert name_matches_spec("20260415-false-oos-nudge", "20260415-false-oos-nudge")

    def test_no_match(self) -> None:
        assert not name_matches_spec("checkout", "20260415-false-oos-nudge")

    def test_rejects_empty(self) -> None:
        assert not name_matches_spec("", "20260415-false-oos-nudge")
        assert not name_matches_spec("anything", "")


class TestPartitionSpecs:
    def _spec(
        self,
        spec_id: str,
        *,
        user_last_commit: str | None = None,
        dir_mtime: str = "",
    ) -> dict:
        return {
            "spec_id": spec_id,
            "name": spec_id.replace("-", " ").title(),
            "path": f".specs/{spec_id}",
            "user_last_commit": user_last_commit,
            "dir_mtime": dir_mtime,
        }

    def test_separates_authored_from_other(self) -> None:
        specs = [
            self._spec("a", user_last_commit=None, dir_mtime="2026-04-26T00:00:00Z"),
            self._spec(
                "b",
                user_last_commit="2026-04-22T00:00:00Z",
                dir_mtime="2026-04-22T00:00:00Z",
            ),
            self._spec("c", user_last_commit=None, dir_mtime="2026-04-25T00:00:00Z"),
        ]
        yours, others = partition_specs(specs)
        assert [s["spec_id"] for s in yours] == ["b"]
        assert [s["spec_id"] for s in others] == ["a", "c"]

    def test_your_specs_sorted_by_user_commit_desc(self) -> None:
        specs = [
            self._spec("old", user_last_commit="2026-01-01T00:00:00Z"),
            self._spec("new", user_last_commit="2026-04-22T00:00:00Z"),
            self._spec("mid", user_last_commit="2026-03-15T00:00:00Z"),
        ]
        yours, _ = partition_specs(specs)
        assert [s["spec_id"] for s in yours] == ["new", "mid", "old"]

    def test_other_specs_sorted_by_dir_mtime_desc(self) -> None:
        specs = [
            self._spec("a", dir_mtime="2026-04-01T00:00:00Z"),
            self._spec("b", dir_mtime="2026-04-26T00:00:00Z"),
            self._spec("c", dir_mtime="2026-04-15T00:00:00Z"),
        ]
        _, others = partition_specs(specs)
        assert [s["spec_id"] for s in others] == ["b", "c", "a"]

    def test_handles_empty_input(self) -> None:
        yours, others = partition_specs([])
        assert yours == []
        assert others == []

    def test_skips_non_dict_entries(self) -> None:
        specs = [
            self._spec("a", user_last_commit="2026-04-22T00:00:00Z"),
            "not a dict",  # type: ignore[list-item]
            None,  # type: ignore[list-item]
        ]
        yours, others = partition_specs(specs)
        assert [s["spec_id"] for s in yours] == ["a"]
        assert others == []
