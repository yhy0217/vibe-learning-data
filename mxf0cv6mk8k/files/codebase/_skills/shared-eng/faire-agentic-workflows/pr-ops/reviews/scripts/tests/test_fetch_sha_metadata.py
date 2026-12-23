"""Tests for fetch_sha_metadata.py."""

from __future__ import annotations

import json
import re
from pathlib import Path

import fetch_sha_metadata

_HEAD = "abc123def456abcdef0123456789abcdef012345"  # 40 hex
_BASE = "0123456789ab0123456789abcdef0123456789ab"  # 40 hex
_RANGE = f"{_BASE}..{_HEAD}"


def _seed_happy(responses):
    """Seed the success-path subprocess responses for a 2-file, 99/0 diff
    with a 2-commit branch."""
    responses[("git", "diff", _RANGE)] = (
        0,
        "diff --git a/a/file.txt b/a/file.txt\n@@\n+hi\n",
        "",
    )
    responses[("git", "diff", "--name-only", _RANGE)] = (
        0,
        "b/file.txt\na/file.txt\n",
        "",
    )
    responses[("git", "diff", "--shortstat", _RANGE)] = (
        0,
        " 2 files changed, 99 insertions(+)\n",
        "",
    )
    responses[("git", "rev-list", "--count", _RANGE)] = (0, "2\n", "")
    responses[("git", "show", "-s", "--format=%s", _HEAD)] = (
        0,
        "feat(pr-ops): add minimal orchestrator\n",
        "",
    )
    responses[("git", "show", "-s", "--format=%an", _HEAD)] = (
        0,
        "Quinn Budan\n",
        "",
    )
    responses[("git", "show", "-s", "--format=%b", _HEAD)] = (
        0,
        "## Summary\n\nBody text\n",
        "",
    )


def _run_main(tmp_path: Path) -> tuple[int, Path, Path, Path, Path, Path]:
    diff_out = tmp_path / "out" / "pr.diff"
    changed_out = tmp_path / "out" / "changed_files.txt"
    changed_lines_out = tmp_path / "out" / "changed_lines.json"
    summary_out = tmp_path / "out" / "pr_summary.json"
    comments_out = tmp_path / "out" / "pr_comments.json"
    argv = [
        "--commit-sha",
        _HEAD,
        "--base-sha",
        _BASE,
        "--diff-out",
        str(diff_out),
        "--changed-files-out",
        str(changed_out),
        "--changed-lines-out",
        str(changed_lines_out),
        "--summary-out",
        str(summary_out),
        "--comments-out",
        str(comments_out),
    ]
    return (
        fetch_sha_metadata.main(argv),
        diff_out,
        changed_out,
        changed_lines_out,
        summary_out,
        comments_out,
    )


# --------- artifact shape and content ---------


def test_writes_five_artifacts(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)

    code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
        _run_main(tmp_path)
    )

    assert code == 0
    assert diff_out.read_text() == "diff --git a/a/file.txt b/a/file.txt\n@@\n+hi\n"
    assert changed_out.read_text() == "a/file.txt\nb/file.txt\n"
    assert json.loads(changed_lines_out.read_text()) == {"files": {}, "deleted": {}}


def test_summary_full_schema_parity_with_pr_mode(fake_subprocess_run, tmp_path):
    """Every PR-mode summary key MUST be present. PR-only fields are null."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())

    # Full PR-mode key set.
    expected_keys = {
        "number",
        "title",
        "author",
        "state",
        "url",
        "body",
        "base_ref",
        "base_sha",
        "head_ref",
        "head_sha",
        "changed_files_count",
        "additions",
        "deletions",
        "commit_count",
        "fetched_at",
    }
    assert set(summary.keys()) == expected_keys

    # PR-only fields are explicitly null.
    assert summary["number"] is None
    assert summary["state"] is None
    assert summary["url"] is None
    assert summary["base_ref"] is None
    assert summary["head_ref"] is None

    # Git-derivable fields populated.
    assert summary["title"] == "feat(pr-ops): add minimal orchestrator"
    assert summary["author"] == "Quinn Budan"
    assert summary["body"] == "## Summary\n\nBody text"
    assert summary["base_sha"] == _BASE
    assert summary["head_sha"] == _HEAD
    assert summary["changed_files_count"] == 2
    assert summary["additions"] == 99
    assert summary["deletions"] == 0
    assert summary["commit_count"] == 2


def test_pr_comments_always_empty(fake_subprocess_run, tmp_path):
    """SHA mode never calls the GitHub API; comments are always the
    empty-comments shape."""
    responses, calls = fake_subprocess_run
    _seed_happy(responses)

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    assert json.loads(comments_out.read_text()) == {
        "review_comments": [],
        "issue_comments": [],
        "unresolved_gate": {"review_comments": [], "issue_comments": []},
        "dedup_pool": {"review_comments": [], "issue_comments": []},
        "stack_dedup_pool": {"source_prs": [], "review_comments": []},
    }
    # Safety net: no `gh` invocation under any flavor.
    assert not any(c[0] == "gh" for c in calls)


# --------- shortstat parsing ---------


def test_shortstat_with_insertions_and_deletions(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "diff", "--shortstat", _RANGE)] = (
        0,
        " 5 files changed, 42 insertions(+), 7 deletions(-)\n",
        "",
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["changed_files_count"] == 5
    assert summary["additions"] == 42
    assert summary["deletions"] == 7


def test_shortstat_deletions_only(fake_subprocess_run, tmp_path):
    """`git diff --shortstat` omits insertions when the diff is pure deletions."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "diff", "--shortstat", _RANGE)] = (
        0,
        " 1 file changed, 13 deletions(-)\n",
        "",
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["changed_files_count"] == 1
    assert summary["additions"] == 0
    assert summary["deletions"] == 13


def test_shortstat_singular_file_phrase(fake_subprocess_run, tmp_path):
    """Single-file diffs use 'file changed' (no 's'). Regex must handle both."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "diff", "--shortstat", _RANGE)] = (
        0,
        " 1 file changed, 1 insertion(+)\n",
        "",
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["changed_files_count"] == 1
    assert summary["additions"] == 1
    assert summary["deletions"] == 0


# --------- empty diff (base == head) ---------


def test_empty_diff_produces_empty_artifacts_and_zero_counts(
    fake_subprocess_run, tmp_path
):
    """Acceptance criterion: empty diff → empty pr.diff, empty
    changed_files.txt, summary with zero counts."""
    same = _HEAD
    responses, _ = fake_subprocess_run
    same_range = f"{same}.." + same
    responses[("git", "diff", same_range)] = (0, "", "")
    responses[("git", "diff", "--name-only", same_range)] = (0, "", "")
    responses[("git", "diff", "--shortstat", same_range)] = (0, "", "")
    responses[("git", "rev-list", "--count", same_range)] = (0, "0\n", "")
    responses[("git", "show", "-s", "--format=%s", same)] = (
        0,
        "feat: a head commit\n",
        "",
    )
    responses[("git", "show", "-s", "--format=%an", same)] = (0, "Alice\n", "")
    responses[("git", "show", "-s", "--format=%b", same)] = (0, "", "")

    diff_out = tmp_path / "out" / "pr.diff"
    changed_out = tmp_path / "out" / "changed_files.txt"
    summary_out = tmp_path / "out" / "pr_summary.json"
    comments_out = tmp_path / "out" / "pr_comments.json"
    code = fetch_sha_metadata.main(
        [
            "--commit-sha",
            same,
            "--base-sha",
            same,
            "--diff-out",
            str(diff_out),
            "--changed-files-out",
            str(changed_out),
            "--changed-lines-out",
            str(tmp_path / "out" / "changed_lines.json"),
            "--summary-out",
            str(summary_out),
            "--comments-out",
            str(comments_out),
        ]
    )
    assert code == 0
    assert diff_out.read_text() == ""
    assert changed_out.read_text() == ""
    assert json.loads((tmp_path / "out" / "changed_lines.json").read_text()) == {
        "files": {},
        "deleted": {},
    }
    summary = json.loads(summary_out.read_text())
    assert summary["changed_files_count"] == 0
    assert summary["additions"] == 0
    assert summary["deletions"] == 0
    assert summary["commit_count"] == 0
    assert summary["body"] is None  # empty body normalized to null
    assert json.loads(comments_out.read_text()) == {
        "review_comments": [],
        "issue_comments": [],
        "unresolved_gate": {"review_comments": [], "issue_comments": []},
        "dedup_pool": {"review_comments": [], "issue_comments": []},
        "stack_dedup_pool": {"source_prs": [], "review_comments": []},
    }


# --------- changed-files sorting ---------


def test_changed_files_sorted_lexically(fake_subprocess_run, tmp_path):
    """Even if `git diff --name-only` returns paths out of order, the
    artifact MUST be lexically sorted (matching PR-mode behavior)."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "diff", "--name-only", _RANGE)] = (
        0,
        "src/z.py\nsrc/a.py\nREADME.md\n",
        "",
    )

    code, _, changed_out, _, _, _ = _run_main(tmp_path)

    assert code == 0
    assert changed_out.read_text() == "README.md\nsrc/a.py\nsrc/z.py\n"


# --------- creates missing output dirs ---------


def test_creates_missing_output_dirs(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)

    deep = tmp_path / "a" / "b" / "c"
    assert not deep.exists()
    code = fetch_sha_metadata.main(
        [
            "--commit-sha",
            _HEAD,
            "--base-sha",
            _BASE,
            "--diff-out",
            str(deep / "pr.diff"),
            "--changed-files-out",
            str(deep / "changed_files.txt"),
            "--changed-lines-out",
            str(deep / "changed_lines.json"),
            "--summary-out",
            str(deep / "pr_summary.json"),
            "--comments-out",
            str(deep / "pr_comments.json"),
        ]
    )

    assert code == 0
    assert deep.is_dir()
    assert (deep / "pr.diff").is_file()
    assert (deep / "pr_comments.json").is_file()


# --------- clock seam ---------


def test_fetched_at_is_utc_z_via_clock_seam(fake_subprocess_run, monkeypatch, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    monkeypatch.setattr(
        fetch_sha_metadata, "_utc_now_iso_z", lambda: "2026-04-21T18:42:10Z"
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["fetched_at"] == "2026-04-21T18:42:10Z"


def test_fetched_at_real_clock_format(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert re.match(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$", summary["fetched_at"])


# --------- commit_count uses rev-list --count ---------


def test_commit_count_from_rev_list(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "rev-list", "--count", _RANGE)] = (0, "17\n", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["commit_count"] == 17


# --------- failure paths ---------


def test_diff_failure_surfaces_stderr(fake_subprocess_run, caplog, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "diff", _RANGE)] = (
        128,
        "",
        "fatal: bad revision",
    )

    with caplog.at_level("ERROR"):
        code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
            _run_main(tmp_path)
        )

    assert code == 1
    assert any("bad revision" in r.message for r in caplog.records)
    # No partial artifacts on failure.
    assert not diff_out.exists()
    assert not changed_out.exists()
    assert not summary_out.exists()
    assert not comments_out.exists()


def test_unreachable_sha_show_failure(fake_subprocess_run, caplog, tmp_path):
    """`git show` on an unreachable head fails after diff succeeded —
    failure must surface and no partial summary is written."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)
    responses[("git", "show", "-s", "--format=%s", _HEAD)] = (
        128,
        "",
        "fatal: bad object " + _HEAD,
    )

    with caplog.at_level("ERROR"):
        code, _, _, _, summary_out, comments_out = _run_main(tmp_path)

    assert code == 1
    assert any("bad object" in r.message for r in caplog.records)
    assert not summary_out.exists()
    assert not comments_out.exists()


# --------- CLI ---------


def test_cli_requires_required_args() -> None:
    """Required args are enforced; --changed-lines-out is optional."""
    import pytest

    with pytest.raises(SystemExit) as exc:
        fetch_sha_metadata.main([])
    assert exc.value.code == 2


def test_omitting_changed_lines_out_skips_artifact(
    fake_subprocess_run, tmp_path
) -> None:
    """External/manual callers may omit --changed-lines-out."""
    responses, _ = fake_subprocess_run
    _seed_happy(responses)

    diff_out = tmp_path / "out" / "pr.diff"
    changed_out = tmp_path / "out" / "changed_files.txt"
    summary_out = tmp_path / "out" / "pr_summary.json"
    comments_out = tmp_path / "out" / "pr_comments.json"
    changed_lines_out = tmp_path / "out" / "changed_lines.json"

    code = fetch_sha_metadata.main(
        [
            "--commit-sha",
            _HEAD,
            "--base-sha",
            _BASE,
            "--diff-out",
            str(diff_out),
            "--changed-files-out",
            str(changed_out),
            "--summary-out",
            str(summary_out),
            "--comments-out",
            str(comments_out),
        ]
    )

    assert code == 0
    assert diff_out.is_file()
    assert changed_out.is_file()
    assert summary_out.is_file()
    assert comments_out.is_file()
    assert not changed_lines_out.exists()


def test_empty_comments_shape_matches_pr_mode(fake_subprocess_run, tmp_path):
    """SHA mode and PR mode must write the same `pr_comments.json` key set.

    `apply_dedup_filter` runs in both modes and is told to read `dedup_pool`
    and nothing else, so a SHA-mode file missing that key leaves the stage
    without its declared input.
    """
    import fetch_pr_metadata
    import fetch_sha_metadata

    sha_mode = fetch_sha_metadata._empty_comments()
    pr_mode = fetch_pr_metadata._build_comments([], [])

    assert sha_mode.keys() == pr_mode.keys()
    for key in ("unresolved_gate", "dedup_pool", "stack_dedup_pool"):
        assert sha_mode[key].keys() == pr_mode[key].keys()


def test_non_utf8_diff_is_written_with_replacement_characters(tmp_path, monkeypatch):
    """A Windows-1252 byte in the diff must not fail SHA-mode metadata."""
    import subprocess

    repo = tmp_path / "repo"
    repo.mkdir()
    monkeypatch.chdir(repo)

    def git(*args: str) -> str:
        return subprocess.run(
            ["git", "-c", "user.name=t", "-c", "user.email=t@t", *args],
            check=True,
            capture_output=True,
            text=True,
        ).stdout.strip()

    git("init", "-q")
    (repo / "a.cs").write_bytes(b"// start\n")
    git("add", ".")
    git("commit", "-q", "-m", "base")
    base = git("rev-parse", "HEAD")
    (repo / "a.cs").write_bytes(b"// start\n// caf\x97 dash\n")
    git("commit", "-q", "-am", "head")
    head = git("rev-parse", "HEAD")
    out = tmp_path / "out"

    fetch_sha_metadata.fetch(
        commit_sha=head,
        base_sha=base,
        diff_out=out / "pr.diff",
        changed_files_out=out / "changed_files.txt",
        summary_out=out / "pr_summary.json",
        comments_out=out / "pr_comments.json",
    )

    assert "+// caf� dash" in (out / "pr.diff").read_text(encoding="utf-8")
    assert (out / "changed_files.txt").read_text() == "a.cs\n"
