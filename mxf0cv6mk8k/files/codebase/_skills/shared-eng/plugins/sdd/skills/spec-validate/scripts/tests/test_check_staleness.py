"""Tests for check_staleness.py"""

import sys
import time
from pathlib import Path
from unittest.mock import patch

# Ensure the scripts directory is importable
SCRIPTS_DIR = Path(__file__).parent.parent
sys.path.insert(0, str(SCRIPTS_DIR))

from check_staleness import (  # noqa: E402
    check_all,
    check_staleness_hybrid,
    is_url,
)

# ---------------------------------------------------------------------------
# is_url
# ---------------------------------------------------------------------------


def test_is_url_https() -> None:
    assert is_url("https://example.com") is True


def test_is_url_http() -> None:
    assert is_url("http://example.com/doc") is True


def test_is_url_local_relative() -> None:
    assert is_url("./local.md") is False


def test_is_url_local_absolute() -> None:
    assert is_url("/abs/path/file.md") is False


def test_is_url_bare_filename() -> None:
    assert is_url("prd.md") is False


# ---------------------------------------------------------------------------
# check_staleness_hybrid — mocked git helpers
# ---------------------------------------------------------------------------

_GIT_PATCH_PREFIX = "check_staleness"


def _make_files(tmp_path: Path) -> tuple[Path, Path]:
    artifact = tmp_path / "artifact.md"
    ref = tmp_path / "ref.md"
    artifact.write_text("# Artifact\n")
    ref.write_text("# Ref\n")
    return artifact, ref


class TestCheckStalenessHybrid:
    def test_both_uncommitted_not_stale(self, tmp_path: Path) -> None:
        """Both files have uncommitted changes → suppress false positive (not stale)."""
        artifact, ref = _make_files(tmp_path)
        with (
            patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.is_tracked", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.has_uncommitted_changes", return_value=True),
        ):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is False
        assert method == "git-both-uncommitted"

    def test_only_ref_uncommitted_is_stale(self, tmp_path: Path) -> None:
        """Only ref has uncommitted changes → stale."""
        artifact, ref = _make_files(tmp_path)

        def _uncommitted(file: Path, cwd: Path) -> bool:
            return file == ref

        with (
            patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.is_tracked", return_value=True),
            patch(
                f"{_GIT_PATCH_PREFIX}.has_uncommitted_changes", side_effect=_uncommitted
            ),
        ):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is True
        assert method == "git-uncommitted"

    def test_both_committed_ref_newer_is_stale(self, tmp_path: Path) -> None:
        """Both committed; ref is newer commit → stale."""
        artifact, ref = _make_files(tmp_path)

        artifact_sha = "aaa"
        ref_sha = "bbb"

        def _sha(file: Path, cwd: Path) -> str:
            return artifact_sha if file == artifact else ref_sha

        with (
            patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.is_tracked", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.has_uncommitted_changes", return_value=False),
            patch(f"{_GIT_PATCH_PREFIX}.get_last_commit_sha", side_effect=_sha),
            # artifact is ancestor of ref → ref is newer
            patch(f"{_GIT_PATCH_PREFIX}.is_ancestor", return_value=True),
        ):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is True
        assert method == "git"

    def test_both_committed_artifact_newer_not_stale(self, tmp_path: Path) -> None:
        """Both committed; artifact is newer commit → not stale."""
        artifact, ref = _make_files(tmp_path)

        artifact_sha = "aaa"
        ref_sha = "bbb"

        def _sha(file: Path, cwd: Path) -> str:
            return artifact_sha if file == artifact else ref_sha

        def _ts(sha: str, cwd: Path) -> int:
            # artifact commit is more recent
            return 2000 if sha == artifact_sha else 1000

        with (
            patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.is_tracked", return_value=True),
            patch(f"{_GIT_PATCH_PREFIX}.has_uncommitted_changes", return_value=False),
            patch(f"{_GIT_PATCH_PREFIX}.get_last_commit_sha", side_effect=_sha),
            # ref is NOT ancestor of artifact and artifact is NOT ancestor of ref
            patch(f"{_GIT_PATCH_PREFIX}.is_ancestor", return_value=False),
            patch(f"{_GIT_PATCH_PREFIX}.get_commit_timestamp", side_effect=_ts),
        ):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is False
        assert method == "git"

    def test_mtime_fallback_ref_newer_is_stale(self, tmp_path: Path) -> None:
        """mtime fallback: ref newer than artifact → stale."""
        artifact, ref = _make_files(tmp_path)

        # Ensure artifact is older by setting mtime explicitly
        old_time = time.time() - 100
        new_time = time.time()
        import os

        os.utime(artifact, (old_time, old_time))
        os.utime(ref, (new_time, new_time))

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is True
        assert method == "mtime"

    def test_mtime_fallback_artifact_newer_not_stale(self, tmp_path: Path) -> None:
        """mtime fallback: artifact newer than ref → not stale."""
        artifact, ref = _make_files(tmp_path)

        import os

        old_time = time.time() - 100
        new_time = time.time()
        os.utime(ref, (old_time, old_time))
        os.utime(artifact, (new_time, new_time))

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            is_stale, method = check_staleness_hybrid(artifact, ref, tmp_path)
        assert is_stale is False
        assert method == "mtime"


# ---------------------------------------------------------------------------
# check_all
# ---------------------------------------------------------------------------


class TestCheckAll:
    def test_file_with_no_references_not_stale(self, tmp_path: Path) -> None:
        """A markdown file with no references should not be stale."""
        md = tmp_path / "spec.md"
        md.write_text("---\ntitle: Test\n---\n\n# Body\n")

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            has_stale, report = check_all(tmp_path)
        assert has_stale is False
        assert "spec.md" in report

    def test_file_with_up_to_date_ref_not_stale(self, tmp_path: Path) -> None:
        """A file whose ref is older should not be stale."""
        import os

        ref = tmp_path / "prd.md"
        ref.write_text("# PRD\n")
        old_time = time.time() - 100
        os.utime(ref, (old_time, old_time))

        artifact = tmp_path / "edd.md"
        artifact.write_text("---\nreferences:\n  - prd.md\n---\n\n# EDD\n")
        new_time = time.time()
        os.utime(artifact, (new_time, new_time))

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            has_stale, report = check_all(tmp_path)
        assert has_stale is False
        assert "UP-TO-DATE" in report

    def test_file_with_missing_ref_report_mentions_missing(
        self, tmp_path: Path
    ) -> None:
        """A reference to a non-existent file should be reported as missing."""
        artifact = tmp_path / "edd.md"
        artifact.write_text("---\nreferences:\n  - nonexistent.md\n---\n\n# EDD\n")

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            has_stale, report = check_all(tmp_path)
        # Missing refs do not count as stale
        assert has_stale is False
        assert "Missing" in report or "nonexistent.md" in report

    def test_file_with_directory_ref_report_mentions_missing(
        self, tmp_path: Path
    ) -> None:
        """A directory reference should be reported as missing like the bash script."""
        (tmp_path / "docs").mkdir()
        artifact = tmp_path / "edd.md"
        artifact.write_text("---\nreferences:\n  - docs\n---\n\n# EDD\n")

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            has_stale, report = check_all(tmp_path)
        assert has_stale is False
        assert "Missing" in report or "docs" in report

    def test_file_with_url_ref_not_stale(self, tmp_path: Path) -> None:
        """URL references should not be checked for staleness."""
        artifact = tmp_path / "spec.md"
        artifact.write_text(
            "---\nreferences:\n  - https://example.com/doc\n---\n\n# Spec\n"
        )

        with patch(f"{_GIT_PATCH_PREFIX}.is_git_repo", return_value=False):
            has_stale, report = check_all(tmp_path)
        assert has_stale is False
        assert "https://example.com/doc" in report
