"""Tests for batch_evaluate_acceptance cohort-CSV path resolution."""

from pathlib import Path

import batch_evaluate_acceptance as bea
import pytest


def _write_cohort(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("repo,pr_number,merge_sha\nbackend,1,aaaaaaaa\n", encoding="utf-8")


def test_absolute_path_used_as_given(tmp_path: Path) -> None:
    csv = tmp_path / "cohort.csv"
    _write_cohort(csv)
    assert bea._resolve_csv_path(csv) == csv


def test_cwd_relative_path_that_exists_wins(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    _write_cohort(tmp_path / "cohort.csv")
    monkeypatch.chdir(tmp_path)
    assert bea._resolve_csv_path(Path("cohort.csv")) == Path("cohort.csv")


def test_checkout_root_relative_path_resolves(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """The executor runs the op from an isolated working dir; a
    checkout-root-relative csv_path must still resolve."""
    relative = Path("faire-agentic-workflows/pr-ops/backfill/cohort.csv")
    _write_cohort(tmp_path / relative)
    monkeypatch.setattr(bea, "_CHECKOUT_ROOT", tmp_path)
    monkeypatch.chdir(tmp_path / "faire-agentic-workflows")  # anywhere else
    assert bea._resolve_csv_path(relative) == tmp_path / relative


def test_missing_path_returned_unchanged_for_error_message(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(bea, "_CHECKOUT_ROOT", tmp_path)
    missing = Path("backfill/does-not-exist.csv")
    assert bea._resolve_csv_path(missing) == missing


def test_load_cohort_reads_checkout_root_relative_csv(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    relative = Path("faire-agentic-workflows/pr-ops/backfill/cohort.csv")
    _write_cohort(tmp_path / relative)
    monkeypatch.setattr(bea, "_CHECKOUT_ROOT", tmp_path)
    rows = bea._load_cohort(relative)
    assert rows == [{"repo": "backend", "pr_number": "1", "merge_sha": "aaaaaaaa"}]


def test_clean_summary_is_success() -> None:
    out = "📊 Profile execution summary:\n  Executed: 13/13\n  Successful: 13\n  Failed: 0\n"
    assert bea._run_output_is_clean(out)


def test_failed_ops_in_summary_is_failure() -> None:
    """execute-profile exits 0 even when ops fail (2026-08-21: 178 key-less
    failures reported as successes) — the summary is the real signal."""
    out = (
        "📊 Profile execution summary:\n  Executed: 4/4\n  Successful: 3\n  Failed: 1\n"
    )
    assert not bea._run_output_is_clean(out)


def test_missing_summary_is_failure() -> None:
    assert not bea._run_output_is_clean("some truncated output with no summary")


def test_graph_execution_error_is_failure() -> None:
    out = "Graph execution error: boom\n📊 Profile execution summary:\n  Failed: 0\n"
    assert not bea._run_output_is_clean(out)


def test_early_failed_zero_does_not_mask_summary_failure() -> None:
    """An incidental 'Failed: 0' before the summary must not win — the
    count is read from the final execution-summary section only."""
    out = (
        "retry status Failed: 0 attempts left\n"
        "📊 Profile execution summary:\n  Executed: 4/4\n  Successful: 3\n  Failed: 1\n"
    )
    assert not bea._run_output_is_clean(out)


def test_early_failed_noise_before_clean_summary_is_success() -> None:
    out = (
        "some op log mentioning Failed: 3 downstream widgets\n"
        "📊 Profile execution summary:\n  Executed: 13/13\n  Successful: 13\n  Failed: 0\n"
    )
    assert bea._run_output_is_clean(out)


def test_failed_count_without_summary_marker_is_failure() -> None:
    assert not bea._run_output_is_clean("Failed: 0\nno summary section here")
