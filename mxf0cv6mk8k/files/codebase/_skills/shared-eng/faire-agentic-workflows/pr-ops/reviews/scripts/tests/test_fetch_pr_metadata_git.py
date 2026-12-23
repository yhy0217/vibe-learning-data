"""Real-git tests for `fetch_pr_metadata.resolve_incremental_base` and the
file snapshots (`snapshot_files`).

`test_fetch_pr_metadata.py` drives the incremental-anchor logic through a fake
`subprocess.run`, which pins the exact git argv but cannot say whether the walk
those argv describe reaches the right answer on a real history — a stub can only
list the commits its author thought of. These tests build the histories instead
and assert the anchor, so the Graphite shapes in CREV-403 stay covered.
"""

from __future__ import annotations

import json
import re
import subprocess
import time
from pathlib import Path
from typing import Any

import fetch_pr_metadata
import fetch_sha_metadata
import pytest
import review_threads_cache
import snapshot_files
from prompt_rendering import render_operation_prompt


class _Repo:
    """A throwaway git repo, driven by porcelain."""

    def __init__(self, path: Path) -> None:
        self.path = path
        self.commits = 0
        path.mkdir(parents=True, exist_ok=True)
        self.git("init", "-q", "-b", "main", ".")
        self.git("config", "user.email", "tests@faire.com")
        self.git("config", "user.name", "Tests")

    def git(self, *args: str) -> str:
        return subprocess.run(
            ["git", "-C", str(self.path), *args],
            check=True,
            text=True,
            capture_output=True,
        ).stdout.strip()

    def commit(self, name: str, contents: str, *, message: str | None = None) -> str:
        # Unique subjects: these commits share an author and an author-date
        # second, and `_reviewed_fork_point` matches rewritten commits on
        # (author, author date, subject).
        self.commits += 1
        (self.path / name).write_text(contents, encoding="utf-8")
        self.git("add", "-A")
        self.git("commit", "-qm", message or f"add {name} ({self.commits})")
        return self.head()

    def head(self) -> str:
        return self.git("rev-parse", "HEAD")


@pytest.fixture
def repo(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> _Repo:
    """A repo that is also the cwd — `fetch_pr_metadata` runs git without `-C`."""
    built = _Repo(tmp_path / "repo")
    monkeypatch.chdir(built.path)
    return built


def _lines_in_window(anchor: str, head: str, pr_base: str) -> dict[str, set[int]]:
    """The head lines a review anchored at `anchor` covers, as `fetch` scopes
    them: lines changed since `anchor`, plus PR lines that were not PR changes
    at `anchor`, narrowed to the `+` lines of the PR diff.
    """
    pr_diff = fetch_pr_metadata._run(["git", "diff", f"{pr_base}...{head}"]).stdout
    pr_lines = fetch_pr_metadata.parse_changed_new_lines(pr_diff)
    changed, full_pr = fetch_pr_metadata._changed_since_review(
        anchor, head, pr_base, pr_lines
    )
    assert not full_pr
    return fetch_pr_metadata.intersect_changed_lines(changed, pr_lines)


def _assert_replayed(repo: _Repo, anchor: str | None, reviewed: str, onto: str) -> None:
    """`anchor` is `reviewed` replayed onto `onto`, the base head sits on now:
    a local commit with `onto` as its parent, so the raw `anchor..head` diff
    carries no upstream changes.
    """
    assert anchor is not None
    assert anchor != reviewed
    assert repo.git("rev-parse", f"{anchor}^") == onto
    head = repo.head()
    assert not fetch_pr_metadata._anchor_on_old_base(anchor, head, onto)


def _raw_lines(anchor: str, head: str) -> dict[str, set[int]]:
    """Every `+` line of the raw `anchor..head` diff, before any filtering."""
    return {
        path: lines
        for path, lines in fetch_pr_metadata.parse_changed_new_lines(
            fetch_pr_metadata._git_diff(anchor, head)
        ).items()
        if lines
    }


def test_ancestor_head_anchors_at_the_reviewed_commit(repo: _Repo) -> None:
    """The plain incremental case: a new commit on top of the reviewed one."""
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("one.txt", "one\n")
    head = repo.commit("two.txt", "two\n")

    assert (
        fetch_pr_metadata.resolve_incremental_base(reviewed, head, "main") == reviewed
    )


def test_pure_restack_onto_moved_trunk_is_an_empty_window(repo: _Repo) -> None:
    """CREV-403. Trunk moves, Graphite replays the branch onto it, and the
    rewritten commits carry the reviewed patches — nothing new to review.

    The trunk commits the restack pulls in sit above `merge-base(reviewed,
    head)`, the fork point of the orphaned copy, so only a walk bounded by the
    PR's base keeps them from counting as new work.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "two\n")

    repo.git("checkout", "-q", "main")
    repo.commit("upstream.txt", "upstream\n")
    trunk = repo.commit("upstream2.txt", "upstream2\n")

    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    head = repo.head()

    assert fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk) == head


def test_restack_with_a_new_commit_reviews_only_that_commit(repo: _Repo) -> None:
    """A restack that also adds real work anchors at the new commit's parent."""
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "two\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")

    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    head = repo.commit("three.txt", "three\n")

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk)

    _assert_replayed(repo, anchor, reviewed, trunk)
    assert _raw_lines(anchor, head) == _lines_in_window(anchor, head, trunk)
    assert _lines_in_window(anchor, head, trunk) == {"three.txt": {1}}


def test_restack_with_an_amended_commit_reviews_only_the_amendment(
    repo: _Repo,
) -> None:
    """An amendment changes the patch id, so the amended commit is new work,
    but only its amended lines are in scope — not the rest of the commit.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "a\nb\nc\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")

    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    (repo.path / "two.txt").write_text("a\nb, revised\nc\n", encoding="utf-8")
    repo.git("commit", "-qam", "revise two", "--amend")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk)

    _assert_replayed(repo, anchor, reviewed, trunk)
    assert _raw_lines(anchor, head) == _lines_in_window(anchor, head, trunk)
    assert _lines_in_window(anchor, head, trunk) == {"two.txt": {2}}


def test_amending_a_one_commit_branch_reviews_only_the_amendment(
    repo: _Repo,
) -> None:
    """The Graphite shape: one commit per branch, amended and force-pushed with
    the base unchanged. Only the amended line is in scope, not the whole PR.
    """
    base = repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("big.txt", "".join(f"line {n}\n" for n in range(1, 51)))
    repo.commit("other.txt", "other\n")
    repo.git("reset", "-q", "--soft", base)
    repo.git("commit", "-qm", "the whole PR")
    reviewed = repo.head()

    lines = [f"line {n}\n" for n in range(1, 51)]
    lines[29] = "line 30, revised\n"
    (repo.path / "big.txt").write_text("".join(lines), encoding="utf-8")
    repo.git("commit", "-qam", "the whole PR", "--amend")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, base)

    assert anchor == reviewed
    assert not fetch_pr_metadata._anchor_on_old_base(anchor, head, base)
    assert _lines_in_window(anchor, head, base) == {"big.txt": {30}}


def test_downstack_and_upstack_both_amended_reviews_only_the_amendment(
    repo: _Repo,
) -> None:
    """Amending the downstack branch and then the upstack one moves the PR base
    and changes the PR's own patch. The downstack edit, in a file this PR also
    changes, is base history and stays out of scope; the upstack amendment is
    the whole window.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "downstack")
    old_downstack_tip = repo.commit("shared.txt", "down 1\ndown 2\n")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("shared.txt", "down 1\ndown 2\nup 1\nup 2\n")

    repo.git("checkout", "-q", "downstack")
    (repo.path / "shared.txt").write_text("down 1, revised\ndown 2\n", encoding="utf-8")
    repo.git("commit", "-qa", "--amend", "--no-edit")
    downstack_tip = repo.head()

    repo.git("checkout", "-q", "upstack")
    repo.git("rebase", "-q", "--onto", downstack_tip, old_downstack_tip, "upstack")
    (repo.path / "shared.txt").write_text(
        "down 1, revised\ndown 2\nup 1\nup 2, revised\n", encoding="utf-8"
    )
    repo.git("commit", "-qam", "revise upstack", "--amend")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, downstack_tip)

    # The amended downstack commit keeps its author, date and subject, so the
    # old copy is found as the reviewed PR's fork point and the replay is clean.
    _assert_replayed(repo, anchor, reviewed, downstack_tip)
    assert _raw_lines(anchor, head) == {"shared.txt": {4}}
    assert _lines_in_window(anchor, head, downstack_tip) == {"shared.txt": {4}}


def test_downstack_squash_merge_is_an_empty_window(repo: _Repo) -> None:
    """CREV-403. The downstack PR lands as a squash commit on trunk and the
    upstack PR is restacked onto it. The squash commit's patch was never
    reviewed on this PR, but it belongs to the base, not to this PR.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "downstack")
    downstack_tip = repo.commit("one.txt", "one\n")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("two.txt", "two\n")

    repo.git("checkout", "-q", "main")
    repo.git("merge", "-q", "--squash", "downstack")
    trunk = repo.commit("one.txt", "one\n", message="squash downstack")

    repo.git("checkout", "-q", "upstack")
    repo.git("rebase", "-q", "--onto", trunk, downstack_tip, "upstack")
    head = repo.head()

    assert fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk) == head


def test_stacked_pr_survives_its_parent_branch_being_amended(repo: _Repo) -> None:
    """CREV-403. Amending the downstack branch restacks the upstack one onto a
    rewritten parent. The upstack PR's own commit is untouched, so its review
    window is empty even though its base branch history was replaced.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "downstack")
    old_downstack_tip = repo.commit("one.txt", "one\n")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("two.txt", "two\n")

    repo.git("checkout", "-q", "downstack")
    (repo.path / "one.txt").write_text("one, revised\n", encoding="utf-8")
    repo.git("commit", "-qam", "revise one", "--amend")
    downstack_tip = repo.head()

    repo.git("checkout", "-q", "upstack")
    repo.git("rebase", "-q", "--onto", downstack_tip, old_downstack_tip, "upstack")
    head = repo.head()

    assert (
        fetch_pr_metadata.resolve_incremental_base(reviewed, head, downstack_tip)
        == head
    )


def test_restack_that_writes_back_text_trunk_changed_reviews_that_line(
    repo: _Repo,
) -> None:
    """Trunk changes `TIMEOUT=10` to `TIMEOUT=30`; after the restack, the amend
    writes `TIMEOUT=10` back. The reviewed tree had the same text, so
    `reviewed..head` has no change on that line, but the PR now reverts trunk
    there. The line was not a PR change at the review, so it is in scope.
    """
    repo.commit("cfg.txt", "NAME=x\nTIMEOUT=10\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("feat.txt", "feat\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("cfg.txt", "NAME=x\nTIMEOUT=30\n")

    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    (repo.path / "cfg.txt").write_text("NAME=x\nTIMEOUT=10\n", encoding="utf-8")
    (repo.path / "feat.txt").write_text("feat, revised\n", encoding="utf-8")
    repo.git("commit", "-qam", "feat", "--amend")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk)

    _assert_replayed(repo, anchor, reviewed, trunk)
    assert _raw_lines(anchor, head) == _lines_in_window(anchor, head, trunk)
    assert _lines_in_window(anchor, head, trunk) == {
        "cfg.txt": {2},
        "feat.txt": {1},
    }


def test_merging_trunk_that_keeps_the_old_text_reviews_that_line(
    repo: _Repo,
) -> None:
    """The same case on the ancestor path: the branch merges trunk and the
    merge resolution keeps `TIMEOUT=10` over trunk's `TIMEOUT=30`.
    """
    repo.commit("cfg.txt", "NAME=x\nTIMEOUT=10\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("feat.txt", "feat\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("cfg.txt", "NAME=x\nTIMEOUT=30\n")

    repo.git("checkout", "-q", "feature")
    repo.git("merge", "-q", "--no-commit", "-s", "ours", trunk)
    repo.git("commit", "-qm", "merge main, keep TIMEOUT=10")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk)

    _assert_replayed(repo, anchor, reviewed, trunk)
    assert _raw_lines(anchor, head) == _lines_in_window(anchor, head, trunk)
    assert _lines_in_window(anchor, head, trunk) == {"cfg.txt": {2}}


def test_restack_onto_moved_trunk_adds_no_lines_the_pr_already_changed(
    repo: _Repo,
) -> None:
    """A PR line whose text is unchanged and that was already a PR change at
    the review stays out of scope, even when trunk moved under the file. The
    anchor is the review replayed onto the new trunk, so trunk's own change in
    that file is not in the raw diff either.
    """
    repo.commit("cfg.txt", "NAME=x\nTIMEOUT=10\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("cfg.txt", "NAME=x\nTIMEOUT=10\nRETRIES=3\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("cfg.txt", "NAME=y\nTIMEOUT=10\n")

    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    repo.commit("feat.txt", "feat\n")
    head = repo.head()

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk)

    _assert_replayed(repo, anchor, reviewed, trunk)
    assert _raw_lines(anchor, head) == _lines_in_window(anchor, head, trunk)
    assert _lines_in_window(anchor, head, trunk) == {"feat.txt": {1}}
    # The file as reviewed, on the current base: trunk's `NAME=y` is there.
    assert repo.git("show", f"{anchor}:cfg.txt") == "NAME=y\nTIMEOUT=10\nRETRIES=3"


def _stack_whose_restack_keeps_old_downstack_text(
    repo: _Repo, *, reword_downstack: bool
) -> tuple[str, str, str]:
    """The downstack branch is amended (`TIMEOUT=30` becomes `TIMEOUT=60`), and
    the upstack restack keeps the old downstack text `TIMEOUT=30`, so the PR
    now reverts the downstack amendment. Returns (reviewed, head, base).
    """
    repo.commit("cfg.txt", "NAME=x\nTIMEOUT=10\n")
    repo.git("checkout", "-qb", "downstack")
    old_downstack_tip = repo.commit("cfg.txt", "NAME=x\nTIMEOUT=30\n")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("feat.txt", "feat\n")

    repo.git("checkout", "-q", "downstack")
    (repo.path / "cfg.txt").write_text("NAME=x\nTIMEOUT=60\n", encoding="utf-8")
    if reword_downstack:
        repo.git("commit", "-qam", "downstack, reworded", "--amend")
    else:
        repo.git("commit", "-qa", "--amend", "--no-edit")
    downstack_tip = repo.head()

    repo.git("checkout", "-q", "upstack")
    repo.git("rebase", "-q", "--onto", downstack_tip, old_downstack_tip, "upstack")
    (repo.path / "cfg.txt").write_text("NAME=x\nTIMEOUT=30\n", encoding="utf-8")
    (repo.path / "feat.txt").write_text("feat, revised\n", encoding="utf-8")
    repo.git("commit", "-qam", "feat", "--amend")
    return reviewed, repo.head(), downstack_tip


def test_restack_that_keeps_old_downstack_text_reviews_that_line(
    repo: _Repo,
) -> None:
    """The amended downstack commit keeps its author, date and subject, as a
    Graphite amend does, so its old copy is the reviewed PR's fork point. The
    old `TIMEOUT=30` was not a PR change at the review, so the line is in scope.
    """
    reviewed, head, base = _stack_whose_restack_keeps_old_downstack_text(
        repo, reword_downstack=False
    )

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, base)

    _assert_replayed(repo, anchor, reviewed, base)
    assert _raw_lines(anchor, head) == {"cfg.txt": {2}, "feat.txt": {1}}
    assert _lines_in_window(anchor, head, base) == {"cfg.txt": {2}, "feat.txt": {1}}


def test_known_gap_restack_keeps_text_from_a_reworded_downstack(
    repo: _Repo,
) -> None:
    """Known gap, pinned so a change to it is deliberate. As above, but the
    downstack amend also rewords the commit, so it has no twin and the reviewed
    PR's fork point falls back to `merge-base(reviewed, new downstack tip)`,
    below the old downstack commit. Its `TIMEOUT=30` then counts as reviewed
    and the line is not in scope. Closing this needs the PR base SHA at review
    time.
    """
    reviewed, head, base = _stack_whose_restack_keeps_old_downstack_text(
        repo, reword_downstack=True
    )

    anchor = fetch_pr_metadata.resolve_incremental_base(reviewed, head, base)

    # The replay from that merge base conflicts on `cfg.txt`, so the anchor
    # stays the reviewed commit, on the old base: the prompts must not send
    # agents to its files.
    assert anchor == reviewed
    assert fetch_pr_metadata._anchor_on_old_base(anchor, head, base)
    assert _lines_in_window(anchor, head, base) == {"feat.txt": {1}}


def test_merge_inside_the_pr_falls_back_to_the_full_pr(repo: _Repo) -> None:
    """patch-id cannot fingerprint a merge, so the PR is reviewed in full."""
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("one.txt", "one\n")

    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")

    repo.git("checkout", "-q", "feature")
    repo.git("commit", "-qam", "reword one", "--amend")
    repo.git("merge", "-q", "--no-ff", "-m", "merge main", trunk)
    head = repo.head()

    assert fetch_pr_metadata.resolve_incremental_base(reviewed, head, trunk) is None


def test_pr_diff_covers_every_branch_file_and_no_base_branch_change(
    repo: _Repo,
) -> None:
    """The PR diff runs from the merge base, as GitHub shows it: every file the
    branch touched, past the 300 that `gh pr diff` can return, and none of the
    commits that landed on the base branch after the branch was cut."""
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    for i in range(301):
        (repo.path / f"f{i:03}.txt").write_text(f"{i}\n", encoding="utf-8")
    repo.git("add", "-A")
    repo.git("commit", "-qm", "add 301 files")
    head = repo.head()
    repo.git("checkout", "-q", "main")
    base = repo.commit("upstream.txt", "upstream\n")

    diff, paths = fetch_pr_metadata._pr_diff(base, head)

    assert paths == [f"f{i:03}.txt" for i in range(301)]
    assert "upstream.txt" not in diff
    assert set(fetch_pr_metadata.parse_changed_new_lines(diff)) == set(paths)


def test_pr_diff_keeps_non_ascii_paths_unescaped(repo: _Repo) -> None:
    """Paths come back as they are in the checkout, not as git's octal-escaped
    quoted form, so later steps can match them against real files."""
    base = repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    head = repo.commit("café.txt", "café\n")

    diff, paths = fetch_pr_metadata._pr_diff(base, head)

    assert paths == ["café.txt"]
    assert list(fetch_pr_metadata.parse_changed_new_lines(diff)) == ["café.txt"]


def _fake_github(
    monkeypatch: pytest.MonkeyPatch,
    *,
    base: str,
    head: str,
    reviewed: str | None,
    already_reviewed: bool = False,
) -> None:
    """Fake every GitHub call `fetch` makes; git runs on the real repo.

    `reviewed` is the commit the last Faire Review saw, or None for a first
    review. `already_reviewed` fakes a same-head match.
    """
    monkeypatch.setattr(
        fetch_pr_metadata,
        "resolve_same_head_decision",
        lambda _traces, _head_sha: (already_reviewed, False, None),
    )
    view = {
        "number": 7,
        "title": "t",
        "author": {"login": "dev"},
        "state": "OPEN",
        "url": "https://example.invalid/pr/7",
        "baseRefName": "main",
        "baseRefOid": base,
        "headRefName": "feature",
        "headRefOid": head,
        "changedFiles": 1,
        "additions": 1,
        "deletions": 0,
    }
    monkeypatch.setattr(fetch_pr_metadata, "_gh_pr_view", lambda *_a, **_k: view)
    monkeypatch.setattr(fetch_pr_metadata, "_gh_pr_issue_comments", lambda *_a: [])
    monkeypatch.setattr(fetch_pr_metadata, "_gh_pr_reviews", lambda *_a: [])
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_resolve_review_threads",
        lambda *_a: review_threads_cache.ResolvedThreads(
            [],
            review_threads_cache.CacheOutcome(
                outcome=review_threads_cache.OUTCOME_DISABLED,
                reason="",
                age_seconds=-1,
            ),
        ),
    )
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_resolve_review_base_from_traces",
        lambda _traces, head_sha, pr_base_sha: (
            None
            if reviewed is None
            else fetch_pr_metadata.resolve_incremental_base(
                reviewed, head_sha, pr_base_sha
            )
        ),
    )


def _fetch(
    repo: _Repo,
    monkeypatch: pytest.MonkeyPatch,
    *,
    base: str,
    head: str,
    reviewed: str | None,
    already_reviewed: bool = False,
) -> tuple[dict[str, Any], Path]:
    """Run `fetch` on the real repo with GitHub faked out (`_fake_github`).
    Returns the stdout summary and the artifact directory."""
    _fake_github(
        monkeypatch,
        base=base,
        head=head,
        reviewed=reviewed,
        already_reviewed=already_reviewed,
    )
    out = repo.path.parent / "artifacts"
    summary = fetch_pr_metadata.fetch(
        repo="r",
        pr_number=7,
        diff_out=out / "pr.diff",
        changed_files_out=out / "changed_files.txt",
        summary_out=out / "pr_summary.json",
        comments_out=out / "pr_comments.json",
        changed_lines_out=out / "changed_lines.json",
        review_base_files_out=out / "review_base",
        pr_full_diff_out=out / "pr_full.diff",
        pr_base_files_out=out / "pr_base",
    )
    return summary, out


def _plant_stale_snapshot(out: Path) -> None:
    """A file left in `review_base/` by an earlier run."""
    stale = out / "review_base" / "cfg.py"
    stale.parent.mkdir(parents=True)
    stale.write_text("stale\n", encoding="utf-8")


def test_incremental_round_stages_each_file_as_the_last_review_saw_it(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Round 1 adds `timeout = 30` and is reviewed; round 2 changes it to
    `timeout = 60`. `pr.diff` is the whole-PR diff, so `30` is in neither its
    `-` nor its `+` lines; only the staged copy shows what the last review saw.
    A file added in round 2 has no earlier version, so nothing is staged for it.
    """
    base = repo.commit("cfg.py", "name = 'x'\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    (repo.path / "cfg.py").write_text("name = 'x'\ntimeout = 60\n", encoding="utf-8")
    head = repo.commit("new.py", "added = True\n")

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=reviewed)

    assert summary["incremental_review"] is True
    assert summary["review_base_on_old_base"] is False
    diff = (out / "pr.diff").read_text(encoding="utf-8")
    assert "+timeout = 60" in diff
    assert "30" not in diff
    assert (out / "review_base" / "cfg.py").read_text(encoding="utf-8") == (
        "name = 'x'\ntimeout = 30\n"
    )
    # Grep and Glob over the reviewed repo must not match the old copies.
    assert (out / "review_base" / ".gitignore").read_text(encoding="utf-8") == "*\n"
    assert not (out / "review_base" / "new.py").exists()
    assert summary["review_base_files_staged"] == 1
    assert summary["review_base_files_skipped"] == 1


def test_file_renamed_in_this_round_is_staged_from_its_old_path(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Round 2 renames `old.py` to `new.py` and edits one line. `new.py` does
    not exist at the review base, so its staged copy is `old.py` as the last
    review saw it."""
    base = repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    round_1 = "a = 1\nb = 2\nc = 3\nd = 4\ntimeout = 30\n"
    reviewed = repo.commit("old.py", round_1)
    repo.git("mv", "old.py", "new.py")
    head = repo.commit("new.py", round_1.replace("timeout = 30", "timeout = 60"))

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=reviewed)

    assert summary["review_base_on_old_base"] is False
    assert (out / "review_base" / "new.py").read_text(encoding="utf-8") == round_1
    assert not (out / "review_base" / "old.py").exists()
    assert summary["review_base_files_staged"] == 1


def test_renamed_file_is_skipped_when_either_path_is_unsafe(
    repo: _Repo, tmp_path: Path
) -> None:
    """The skip rules apply to the old path too: a file moved out of a skill
    directory is not staged, so earlier-round PR content cannot plant it."""
    contents = "a = 1\nb = 2\nc = 3\n"
    (repo.path / ".claude" / "skills").mkdir(parents=True)
    review_base = repo.commit(".claude/skills/tool.py", contents)
    repo.git("mv", ".claude/skills/tool.py", "tool.py")
    repo.git("commit", "-qm", "move tool")
    head = repo.head()
    out = tmp_path / "review_base"

    result = snapshot_files.stage_snapshot(out, review_base, ["tool.py"], head)

    assert result == {"staged": 0, "skipped": 1}
    assert not (out / "tool.py").exists()


def test_review_base_on_an_old_base_stages_nothing(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Files at a review base on an older PR base also differ by upstream
    changes, so none are staged, and a snapshot from an earlier run is removed.
    """
    reviewed, head, base = _stack_whose_restack_keeps_old_downstack_text(
        repo, reword_downstack=True
    )
    _plant_stale_snapshot(repo.path.parent / "artifacts")

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=reviewed)

    assert summary["incremental_review"] is True
    assert summary["review_base_on_old_base"] is True
    assert not (out / "review_base").exists()
    assert summary["review_base_files_staged"] == 0


def test_first_review_stages_no_review_base_but_stages_pr_base(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A first review has no earlier round, so `review_base/` stays empty, but
    `pr_base/` holds the code before the PR, including a file the PR renamed,
    under its new path. `pr_full.diff` is the same diff as `pr.diff`."""
    lines = "".join(f"line {n}\n" for n in range(1, 6))
    repo.commit("old.py", lines)
    base = repo.commit("cfg.py", "name = 'x'\n")
    repo.git("checkout", "-qb", "feature")
    repo.git("mv", "old.py", "new.py")
    repo.commit("new.py", lines.replace("line 3", "line 3, revised"))
    head = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    _plant_stale_snapshot(repo.path.parent / "artifacts")

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=None)

    assert summary["incremental_review"] is False
    assert not (out / "review_base").exists()
    assert summary["review_base_files_staged"] == 0
    assert (out / "pr_full.diff").read_text(encoding="utf-8") == (
        out / "pr.diff"
    ).read_text(encoding="utf-8")
    assert (out / "pr_base" / "cfg.py").read_text(encoding="utf-8") == "name = 'x'\n"
    assert (out / "pr_base" / "new.py").read_text(encoding="utf-8") == lines
    assert (out / "pr_base" / ".gitignore").read_text(encoding="utf-8") == "*\n"
    assert summary["pr_base_files_staged"] == 2


def test_already_reviewed_head_clears_both_snapshots_without_staging_them(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A same-head run skips the model review chain and `grade_finding`, the
    only readers of `review_base/` and `pr_base/`, so both directories are
    cleared (copies left by an earlier run are removed) and nothing is staged,
    also on an incremental round that would otherwise stage `review_base/`.
    `pr_full.diff` is cheap and still written."""
    base = repo.commit("cfg.py", "name = 'x'\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    head = repo.commit("cfg.py", "name = 'x'\ntimeout = 60\n")
    artifacts = repo.path.parent / "artifacts"
    _plant_stale_snapshot(artifacts)
    stale = artifacts / "pr_base" / "cfg.py"
    stale.parent.mkdir(parents=True)
    stale.write_text("stale\n", encoding="utf-8")

    summary, out = _fetch(
        repo,
        monkeypatch,
        base=base,
        head=head,
        reviewed=reviewed,
        already_reviewed=True,
    )

    assert summary["already_reviewed"] is True
    assert summary["incremental_review"] is True
    assert summary["review_base_on_old_base"] is False
    assert not (out / "review_base").exists()
    assert not (out / "pr_base").exists()
    for key in (
        "review_base_files_staged",
        "review_base_files_skipped",
        "pr_base_files_staged",
        "pr_base_files_skipped",
    ):
        assert summary[key] == 0
    assert "+timeout = 60" in (out / "pr_full.diff").read_text(encoding="utf-8")


# The "find one file in `pr_full.diff`" Grep pattern, as each prompt words it.
_FULL_DIFF_RECIPE_RE = re.compile(
    r"`Grep` it with `output_mode: content` and `-n` for "
    r"`(\^diff --git [^`]*<path>\$)`"
)


@pytest.mark.parametrize(
    ("operation_name", "fetch_pr_metadata_outputs"),
    [
        (
            "perform_reviews",
            {"incremental_review": True, "review_base_sha": "a", "head_sha": "b"},
        ),
        (
            "cursor_review",
            {"incremental_review": True, "review_base_sha": "a", "head_sha": "b"},
        ),
        ("grade_finding", None),
    ],
)
def test_pr_full_diff_recipe_finds_renamed_and_unrenamed_files(
    repo: _Repo,
    monkeypatch: pytest.MonkeyPatch,
    operation_name: str,
    fetch_pr_metadata_outputs: dict | None,
) -> None:
    """Agents know a file by its head path. A renamed file's header in
    `pr_full.diff` is `diff --git a/<old> b/<new>`, so the prompt's pattern,
    with the head path filled in and escaped, must find exactly that header
    for a renamed file and for one whose path did not change."""
    lines = "".join(f"line {n}\n" for n in range(1, 6))
    (repo.path / "src").mkdir()
    repo.commit("src/old_name.py", lines)
    base = repo.commit("cfg[1].py", "name = 'x'\n")
    repo.git("checkout", "-qb", "feature")
    repo.git("mv", "src/old_name.py", "src/new_name.py")
    repo.commit("src/new_name.py", lines.replace("line 3", "line 3, revised"))
    head = repo.commit("cfg[1].py", "name = 'x'\ntimeout = 30\n")
    _summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=None)
    full_diff = (out / "pr_full.diff").read_text(encoding="utf-8")
    assert "diff --git a/src/old_name.py b/src/new_name.py\n" in full_diff

    rendered = " ".join(
        render_operation_prompt(
            operation_name,
            mode="shadow",
            fetch_pr_metadata=fetch_pr_metadata_outputs,
        ).split()
    )
    recipe = _FULL_DIFF_RECIPE_RE.search(rendered)
    assert recipe is not None
    for head_path, header in (
        ("src/new_name.py", "diff --git a/src/old_name.py b/src/new_name.py"),
        ("cfg[1].py", "diff --git a/cfg[1].py b/cfg[1].py"),
    ):
        pattern = recipe.group(1).replace("<path>", re.escape(head_path))
        assert re.findall(pattern, full_diff, re.MULTILINE) == [header]
    # The earlier `diff --git a/<path>` recipe missed the renamed file.
    assert "diff --git a/src/new_name.py" not in full_diff


def test_incremental_round_keeps_the_three_versions_apart(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """Round 1 changes `b = 2` to `b = 20` and `t = 3` to `t = 30`; round 2
    changes `t = 30` to `t = 60`. `pr.diff` keeps only round 2's hunk, so it
    has no `b = 20`. `pr_full.diff` keeps both hunks of the whole PR,
    `pr_base/` holds the code before the PR, and `review_base/` the code the
    last review saw.
    """
    filler = "".join(f"pad_{n} = {n}\n" for n in range(20))
    original = f"b = 2\n{filler}t = 3\n"
    base = repo.commit("cfg.py", original)
    repo.git("checkout", "-qb", "feature")
    round_1 = f"b = 20\n{filler}t = 30\n"
    reviewed = repo.commit("cfg.py", round_1)
    head = repo.commit("cfg.py", f"b = 20\n{filler}t = 60\n")

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=reviewed)

    assert summary["incremental_review"] is True
    round_diff = (out / "pr.diff").read_text(encoding="utf-8")
    full_diff = (out / "pr_full.diff").read_text(encoding="utf-8")
    assert "+t = 60" in round_diff
    assert "b = 20" not in round_diff
    assert "+b = 20" in full_diff
    assert "+t = 60" in full_diff
    assert (out / "pr_base" / "cfg.py").read_text(encoding="utf-8") == original
    assert (out / "review_base" / "cfg.py").read_text(encoding="utf-8") == round_1


def test_old_base_round_still_stages_pr_base(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """`pr_base/` comes from the merge base of the current PR base and head,
    so it does not depend on whether the review base could be replayed."""
    reviewed, head, base = _stack_whose_restack_keeps_old_downstack_text(
        repo, reword_downstack=True
    )

    summary, out = _fetch(repo, monkeypatch, base=base, head=head, reviewed=reviewed)

    assert summary["review_base_on_old_base"] is True
    assert not (out / "review_base").exists()
    assert (out / "pr_base" / "cfg.txt").read_text(encoding="utf-8") == (
        "NAME=x\nTIMEOUT=60\n"
    )
    assert not (out / "pr_base" / "feat.txt").exists()


def test_sha_mode_stages_the_same_pre_pr_artifacts(repo: _Repo, tmp_path: Path) -> None:
    """`grade_finding` reads `pr_full.diff` and `pr_base/` in SHA mode too."""
    base = repo.commit("cfg.py", "name = 'x'\n")
    head = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    out = tmp_path / "sha"

    fetch_sha_metadata.fetch(
        commit_sha=head,
        base_sha=base,
        diff_out=out / "pr.diff",
        changed_files_out=out / "changed_files.txt",
        summary_out=out / "pr_summary.json",
        comments_out=out / "pr_comments.json",
        pr_full_diff_out=out / "pr_full.diff",
        pr_base_files_out=out / "pr_base",
    )

    assert (out / "pr_full.diff").read_text(encoding="utf-8") == (
        out / "pr.diff"
    ).read_text(encoding="utf-8")
    assert (out / "pr_base" / "cfg.py").read_text(encoding="utf-8") == "name = 'x'\n"


def test_staging_skips_files_with_no_safe_text_version(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    """Only regular text files within the size limit, at safe paths, are
    staged. Paths with glob characters are read literally."""
    monkeypatch.setattr(snapshot_files, "MAX_FILE_BYTES", 64)
    (repo.path / "app").mkdir()
    (repo.path / "app" / "[id].tsx").write_text("route\n", encoding="utf-8")
    (repo.path / "binary.dat").write_bytes(b"head\0tail\n")
    (repo.path / "large.txt").write_text("x" * 65, encoding="utf-8")
    (repo.path / "link").symlink_to("app/[id].tsx")
    (repo.path / ".claude" / "skills" / "s").mkdir(parents=True)
    (repo.path / ".claude" / "skills" / "s" / "SKILL.md").write_text(
        "skill\n", encoding="utf-8"
    )
    repo.git("add", "-A")
    repo.git("update-index", "--add", "--cacheinfo", f"160000,{'a' * 40},submodule")
    repo.git("commit", "-qm", "files")
    review_base = repo.head()
    out = tmp_path / "review_base"

    result = snapshot_files.stage_snapshot(
        out,
        review_base,
        [
            "app/[id].tsx",
            "app/a].tsx",
            "binary.dat",
            "large.txt",
            "link",
            "submodule",
            ".claude/skills/s/SKILL.md",
            "../outside.txt",
            "/etc/hosts",
            "app/./[id].tsx",
        ],
        review_base,
    )

    assert sorted(
        p.relative_to(out).as_posix() for p in out.rglob("*") if p.is_file()
    ) == [".gitignore", "app/[id].tsx"]
    assert (out / "app" / "[id].tsx").read_text(encoding="utf-8") == "route\n"
    assert result == {"staged": 1, "skipped": 9}
    assert not (tmp_path / "outside.txt").exists()


def test_snapshot_is_ignored_inside_the_checkout_and_still_readable(
    repo: _Repo,
) -> None:
    """The generated `.gitignore` keeps the snapshot out of git-ignore-aware
    search (`Grep`, `Glob`) even when the repo does not ignore
    `.stored_answers/`. The repo's own root `.gitignore` at the review base is
    not staged over it, and a staged nested `.gitignore` cannot re-include
    files under the ignored directory."""
    (repo.path / "sub").mkdir()
    (repo.path / "sub" / ".gitignore").write_text("!*\n", encoding="utf-8")
    (repo.path / "sub" / "old.py").write_text("removed = 1\n", encoding="utf-8")
    repo.commit(".gitignore", "!review_base\n")
    review_base = repo.head()
    out = repo.path / ".stored_answers" / "review_base"

    result = snapshot_files.stage_snapshot(
        out,
        review_base,
        [".gitignore", "sub/.gitignore", "sub/old.py"],
        review_base,
    )

    assert (out / ".gitignore").read_text(encoding="utf-8") == "*\n"
    assert (out / "sub" / "old.py").read_text(encoding="utf-8") == "removed = 1\n"
    assert result == {"staged": 2, "skipped": 1}
    assert repo.git("status", "--porcelain", "--untracked-files=all") == ""


def test_staging_removes_a_symlinked_output_dir_without_touching_its_target(
    repo: _Repo, tmp_path: Path
) -> None:
    review_base = repo.commit("cfg.py", "name = 'x'\n")
    elsewhere = tmp_path / "elsewhere"
    elsewhere.mkdir()
    (elsewhere / "keep.txt").write_text("keep\n", encoding="utf-8")
    out = tmp_path / "review_base"
    out.symlink_to(elsewhere, target_is_directory=True)

    result = snapshot_files.stage_snapshot(out, review_base, ["cfg.py"], review_base)

    assert result == {"staged": 1, "skipped": 0}
    assert not out.is_symlink()
    assert (out / "cfg.py").read_text(encoding="utf-8") == "name = 'x'\n"
    assert sorted(p.name for p in elsewhere.iterdir()) == ["keep.txt"]


def test_fetch_cli_wires_review_base_files_out(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    """`--review-base-files-out` reaches `fetch`, and the counts reach stdout."""
    seen: dict[str, Any] = {}

    def fake_fetch(**kwargs: Any) -> dict[str, Any]:
        seen.update(kwargs)
        return {"review_base_files_staged": 0}

    monkeypatch.setattr(fetch_pr_metadata, "fetch", fake_fetch)
    code = fetch_pr_metadata.main(
        [
            "--repo",
            "r",
            "--pr-number",
            "7",
            "--diff-out",
            "d",
            "--changed-files-out",
            "c",
            "--summary-out",
            "s",
            "--comments-out",
            "m",
            "--review-base-files-out",
            "rb",
        ]
    )

    assert code == 0
    assert seen["review_base_files_out"] == Path("rb")
    assert json.loads(capsys.readouterr().out) == {"review_base_files_staged": 0}


def _count_git_processes(monkeypatch: pytest.MonkeyPatch) -> list[list[str]]:
    """Record every git process `snapshot_files` starts (all start in
    `_start_git`)."""
    calls: list[list[str]] = []
    real = snapshot_files._start_git

    def counting(argv: list[str], stdin: Any, stderr: int) -> subprocess.Popen[bytes]:
        calls.append(argv)
        return real(argv, stdin, stderr)

    monkeypatch.setattr(snapshot_files, "_start_git", counting)
    return calls


def _commands(calls: list[list[str]]) -> list[str]:
    """`git` subcommand and its first option, e.g. `cat-file --batch`."""
    names = []
    for argv in calls:
        args = argv[1:] if argv[0] == "--literal-pathspecs" else argv
        names.append(f"{args[0]} {args[1]}")
    return names


def test_staging_two_thousand_files_does_not_start_git_per_file(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    """A codemod PR can change thousands of files, and `pr_base/` is staged on
    every round, so staging must not start git processes per file or per
    folder: one rename `diff`, one `ls-tree` per 1000 paths, one
    `cat-file --batch-check` and one `cat-file --batch`."""
    count = 2000
    for n in range(count):
        folder = repo.path / f"pkg{n % 40}"
        folder.mkdir(exist_ok=True)
        (folder / f"f{n}.py").write_text(f"value = {n}\n", encoding="utf-8")
    repo.git("add", "-A")
    repo.git("commit", "-qm", "before")
    snapshot = repo.head()
    for n in range(count):
        (repo.path / f"pkg{n % 40}" / f"f{n}.py").write_text(
            f"value = {n + 1}\n", encoding="utf-8"
        )
    repo.git("commit", "-qam", "after")
    head = repo.head()
    paths = [f"pkg{n % 40}/f{n}.py" for n in range(count)]
    calls = _count_git_processes(monkeypatch)
    out = tmp_path / "pr_base"

    started = time.perf_counter()
    result = snapshot_files.stage_snapshot(out, snapshot, paths, head)
    elapsed = time.perf_counter() - started

    assert result == {"staged": count, "skipped": 0}
    assert (out / "pkg7" / "f1287.py").read_text(encoding="utf-8") == "value = 1287\n"
    assert _commands(calls) == [
        "diff -M",
        "ls-tree -r",
        "ls-tree -r",
        "cat-file --batch-check",
        "cat-file --batch",
    ]
    print(f"staged {count} files with {len(calls)} git processes in {elapsed:.2f}s")


def _sizable_blobs(repo: _Repo, count: int, size: int) -> tuple[str, dict[str, bytes]]:
    """Commit `count` distinct text files of `size` bytes each."""
    contents = {}
    for n in range(count):
        line = f"blob {n} ".encode() + b"x" * 70 + b"\n"
        content = (line * (size // len(line) + 1))[:size]
        (repo.path / f"big{n}.txt").write_bytes(content)
        contents[f"big{n}.txt"] = content
    repo.git("add", "-A")
    repo.git("commit", "-qm", "sizable blobs")
    return repo.head(), contents


def test_sizable_blobs_stream_through_one_batch_process(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    """Six blobs near the 1 MiB limit come from one `cat-file --batch`
    process, and each is written before the next is read, so memory holds one
    blob at a time, not the whole PR."""
    snapshot, contents = _sizable_blobs(repo, 6, 1000 * 1024)
    calls = _count_git_processes(monkeypatch)
    events: list[str] = []
    real_read, real_write = snapshot_files._read_exactly, snapshot_files._write_inside

    def reading(stream: Any, size: int) -> bytes:
        events.append("read")
        return real_read(stream, size)

    def writing(root: Path, path: str, content: bytes) -> bool:
        events.append("write")
        return real_write(root, path, content)

    monkeypatch.setattr(snapshot_files, "_read_exactly", reading)
    monkeypatch.setattr(snapshot_files, "_write_inside", writing)
    out = tmp_path / "pr_base"

    result = snapshot_files.stage_snapshot(out, snapshot, sorted(contents), snapshot)

    assert result == {"staged": 6, "skipped": 0}
    for name, content in contents.items():
        assert (out / name).read_bytes() == content
    assert _commands(calls).count("cat-file --batch") == 1
    assert events == ["read", "write"] * 6


def test_a_batch_process_that_stops_early_keeps_the_blobs_read_so_far(
    repo: _Repo,
    monkeypatch: pytest.MonkeyPatch,
    tmp_path: Path,
    caplog: pytest.LogCaptureFixture,
) -> None:
    """When `cat-file --batch` ends in the middle of a blob and exits nonzero,
    the complete blobs before it are staged, the rest are skipped, nothing
    raises, and the process is reaped."""
    snapshot, contents = _sizable_blobs(repo, 3, 4096)
    names = sorted(contents)
    oids = {name: repo.git("rev-parse", f"{snapshot}:{name}") for name in names}
    first_oid = min(oids.values())
    cut = len(f"{first_oid} blob 4096\n") + 4096 + 1 + 100
    started: list[subprocess.Popen[bytes]] = []
    real = snapshot_files._start_git

    def truncated(argv: list[str], stdin: Any, stderr: int) -> subprocess.Popen[bytes]:
        if argv != ["cat-file", "--batch"]:
            return real(argv, stdin, stderr)
        process = subprocess.Popen(
            ["sh", "-c", f"git cat-file --batch | head -c {cut}; exit 3"],
            stdin=stdin,
            stdout=subprocess.PIPE,
            stderr=stderr,
        )
        started.append(process)
        return process

    monkeypatch.setattr(snapshot_files, "_start_git", truncated)
    out = tmp_path / "pr_base"

    result = snapshot_files.stage_snapshot(out, snapshot, names, snapshot)

    assert result == {"staged": 1, "skipped": 2}
    first = next(name for name in names if oids[name] == first_oid)
    assert (out / first).read_bytes() == contents[first]
    assert started[0].returncode is not None
    assert "returned 1 of 3 blob(s)" in caplog.text


def test_staging_reads_root_paths_when_run_from_a_subdirectory(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    """From a subdirectory, `git ls-tree <sha>:` lists that subdirectory, not
    the root. Staging must still read every path from the repository root, so
    `cfg.py` gets the root file's content, not `app/cfg.py`'s, and a path
    with glob characters names only itself."""
    (repo.path / "app").mkdir()
    (repo.path / "app" / "cfg.py").write_text("app = 1\n", encoding="utf-8")
    (repo.path / "app" / "[id].tsx").write_text("route\n", encoding="utf-8")
    (repo.path / "app" / "i.tsx").write_text("not the route\n", encoding="utf-8")
    snapshot = repo.commit("cfg.py", "root = 1\n")
    monkeypatch.chdir(repo.path / "app")
    out = tmp_path / "pr_base"

    result = snapshot_files.stage_snapshot(
        out, snapshot, ["cfg.py", "app/cfg.py", "app/[id].tsx"], snapshot
    )

    assert result == {"staged": 3, "skipped": 0}
    assert (out / "cfg.py").read_text(encoding="utf-8") == "root = 1\n"
    assert (out / "app" / "cfg.py").read_text(encoding="utf-8") == "app = 1\n"
    assert (out / "app" / "[id].tsx").read_text(encoding="utf-8") == "route\n"


def test_blob_batch_is_split_by_reported_size_not_by_lines(
    repo: _Repo, tmp_path: Path
) -> None:
    """Blob content can hold newlines and lines that look like a
    `cat-file --batch` header; each file still gets exactly its own bytes."""
    tricky = "line one\n0123456789abcdef0123456789abcdef01234567 blob 9\n\n\nend"
    (repo.path / "b.txt").write_text("second\n", encoding="utf-8")
    snapshot = repo.commit("a.txt", tricky)
    out = tmp_path / "pr_base"

    result = snapshot_files.stage_snapshot(out, snapshot, ["a.txt", "b.txt"], snapshot)

    assert result == {"staged": 2, "skipped": 0}
    assert (out / "a.txt").read_text(encoding="utf-8") == tricky
    assert (out / "b.txt").read_text(encoding="utf-8") == "second\n"


def test_a_missing_path_with_a_carriage_return_does_not_shift_other_files(
    repo: _Repo, tmp_path: Path
) -> None:
    """`cat-file --batch-check` answers one LF-framed line per path and echoes
    a missing path in its answer. A CR or a Unicode line separator in that
    path must not split the answer, or every later file would get the next
    file's bytes. Paths with those characters stay supported."""
    (repo.path / "b.txt").write_text("bee\n", encoding="utf-8")
    (repo.path / "c.txt").write_text("sea!\n", encoding="utf-8")
    (repo.path / "d\ru\u2028.txt").write_text("odd name\n", encoding="utf-8")
    snapshot = repo.commit("e.txt", "eee\n")
    out = tmp_path / "pr_base"
    paths = ["a\rname", "b.txt", "c.txt", "d\ru\u2028.txt", "e.txt"]

    result = snapshot_files.stage_snapshot(out, snapshot, paths, snapshot)

    assert result == {"staged": 4, "skipped": 1}
    assert not (out / "a\rname").exists()
    assert (out / "b.txt").read_text(encoding="utf-8") == "bee\n"
    assert (out / "c.txt").read_text(encoding="utf-8") == "sea!\n"
    assert (out / "d\ru\u2028.txt").read_text(encoding="utf-8") == "odd name\n"
    assert (out / "e.txt").read_text(encoding="utf-8") == "eee\n"


def _raise_os_error(_out_dir: Path) -> None:
    raise OSError(28, "No space left on device")


def test_staging_failure_never_fails_the_pr_metadata_step(
    repo: _Repo,
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    """When the snapshot directory cannot be cleared (a full disk or a
    permission error), `fetch_pr_metadata` still writes every other output,
    reports the snapshots as 0, and exits 0, so the later steps run."""
    base = repo.commit("cfg.py", "name = 'x'\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    head = repo.commit("cfg.py", "name = 'x'\ntimeout = 60\n")
    _fake_github(monkeypatch, base=base, head=head, reviewed=reviewed)
    monkeypatch.setattr(snapshot_files, "_clear", _raise_os_error)
    out = repo.path.parent / "artifacts"
    names = {
        "--diff-out": "pr.diff",
        "--changed-files-out": "changed_files.txt",
        "--changed-lines-out": "changed_lines.json",
        "--summary-out": "pr_summary.json",
        "--comments-out": "pr_comments.json",
        "--pr-full-diff-out": "pr_full.diff",
        "--review-base-files-out": "review_base",
        "--pr-base-files-out": "pr_base",
    }
    argv = ["--repo", "r", "--pr-number", "7"]
    for flag, name in names.items():
        argv += [flag, str(out / name)]

    code = fetch_pr_metadata.main(argv)

    assert code == 0
    summary = json.loads(capsys.readouterr().out)
    for key in (
        "review_base_files_staged",
        "review_base_files_skipped",
        "pr_base_files_staged",
        "pr_base_files_skipped",
    ):
        assert summary[key] == 0
    assert "+timeout = 60" in (out / "pr.diff").read_text(encoding="utf-8")
    for name in ("changed_files.txt", "changed_lines.json", "pr_comments.json"):
        assert (out / name).is_file()
    assert json.loads((out / "pr_summary.json").read_text())["head_sha"] == head
    assert "+timeout = 60" in (out / "pr_full.diff").read_text(encoding="utf-8")


def test_staging_failure_never_fails_the_sha_metadata_step(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    base = repo.commit("cfg.py", "name = 'x'\n")
    head = repo.commit("cfg.py", "name = 'x'\ntimeout = 30\n")
    monkeypatch.setattr(snapshot_files, "_clear", _raise_os_error)
    out = tmp_path / "sha"

    code = fetch_sha_metadata.main(
        [
            "--commit-sha",
            head,
            "--base-sha",
            base,
            "--diff-out",
            str(out / "pr.diff"),
            "--changed-files-out",
            str(out / "changed_files.txt"),
            "--summary-out",
            str(out / "pr_summary.json"),
            "--comments-out",
            str(out / "pr_comments.json"),
            "--pr-full-diff-out",
            str(out / "pr_full.diff"),
            "--pr-base-files-out",
            str(out / "pr_base"),
        ]
    )

    assert code == 0
    assert "+timeout = 30" in (out / "pr.diff").read_text(encoding="utf-8")
    assert (out / "pr_summary.json").is_file()


def test_pr_full_diff_write_failure_never_fails_the_step(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    """`write_text_or_skip` logs the failure and leaves no partial file."""
    blocker = tmp_path / "not_a_dir"
    blocker.write_text("file\n", encoding="utf-8")

    snapshot_files.write_text_or_skip(blocker / "pr_full.diff", "diff\n")

    assert not (blocker / "pr_full.diff").exists()
    assert "continuing without it" in caplog.text


def _pr_deleted(pr_base: str, head: str) -> dict[str, set[int]]:
    pr_diff = fetch_pr_metadata._run(["git", "diff", f"{pr_base}...{head}"]).stdout
    return fetch_pr_metadata.parse_deleted_old_lines(pr_diff)


def test_deleted_since_review_keeps_only_this_rounds_deletion(repo: _Repo) -> None:
    """Two deleted lines with the same text: only the one deleted after the
    review is eligible, matched by position rather than by text."""
    base = repo.commit("a.txt", "x\n}\nabort()\n}\ny\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("a.txt", "x\nabort()\n}\ny\n")
    head = repo.commit("a.txt", "x\nabort()\ny\n")

    deleted = fetch_pr_metadata._deleted_since_review(
        reviewed, head, base, _pr_deleted(base, head)
    )

    assert _pr_deleted(base, head) == {"a.txt": {2, 4}}
    assert deleted == {"a.txt": {4}}


def test_deleted_since_review_is_none_when_the_base_moved(repo: _Repo) -> None:
    """After a restack the reviewed deletions use another base's numbers, so
    the caller keeps every PR deletion."""
    repo.commit("a.txt", "x\n}\ny\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("a.txt", "x\ny\n")
    repo.git("checkout", "-q", "main")
    new_base = repo.commit("b.txt", "upstream\n")
    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", "main")
    head = repo.commit("c.txt", "more\n")

    assert (
        fetch_pr_metadata._deleted_since_review(
            reviewed, head, new_base, _pr_deleted(new_base, head)
        )
        is None
    )


def test_deleted_since_review_matches_non_ascii_paths(repo: _Repo) -> None:
    """Reviewed deletions use unquoted paths, so a non-ASCII file still
    subtracts the lines deleted before the review."""
    base = repo.commit("café.txt", "x\nold\nnew\ny\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("café.txt", "x\nnew\ny\n")
    head = repo.commit("café.txt", "x\ny\n")
    pr_diff = fetch_pr_metadata._run(
        ["git", "-c", "core.quotePath=false", "diff", f"{base}...{head}"]
    ).stdout
    pr_deleted = fetch_pr_metadata.parse_deleted_old_lines(pr_diff)

    assert pr_deleted == {"café.txt": {2, 3}}
    assert fetch_pr_metadata._deleted_since_review(
        reviewed, head, base, pr_deleted
    ) == {"café.txt": {3}}
