"""Tests for `fetch_pr_metadata.resolve_rebase_of_reviewed`.

The proof decides that a run makes no model call and leaves the PR as it is,
so the histories are built with real git: a stubbed `subprocess.run` cannot
show that a tree comparison or a `git merge-tree` replay gives the right
answer.
"""

from __future__ import annotations

import datetime
import json
import subprocess
from pathlib import Path

import approve_pr
import fetch_pr_metadata
import pytest
from test_fetch_pr_metadata import _REVIEWS_ARGV, _run_main, _seed_happy_responses
from test_fetch_pr_metadata_git import _Repo


@pytest.fixture
def repo(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> _Repo:
    built = _Repo(tmp_path / "repo")
    monkeypatch.chdir(built.path)
    return built


@pytest.fixture
def base_change_checks(monkeypatch: pytest.MonkeyPatch) -> list[datetime.datetime]:
    """No base-branch change on GitHub; records each time it was asked about."""
    calls: list[datetime.datetime] = []

    def _unchanged(repo: str, pr_number: int, since: datetime.datetime) -> bool:
        calls.append(since)
        return False

    monkeypatch.setattr(fetch_pr_metadata, "_base_changed_since", _unchanged)
    return calls


def _trace(sha: str, *, day: int = 10, source_id: int = 1) -> dict:
    return {
        "timestamp": datetime.datetime(2026, 6, day, tzinfo=datetime.UTC),
        "sha": sha,
        "kind": "approval",
        "source": "review",
        "url": None,
        "source_id": source_id,
    }


def _resolve(
    traces: list[dict],
    head: str,
    base: str,
    *,
    run_mode: str = "production",
    requested_by: str | None = None,
) -> str | None:
    return fetch_pr_metadata.resolve_rebase_of_reviewed(
        traces,
        head,
        base,
        repo="shared-eng",
        pr_number=519,
        run_mode=run_mode,
        requested_by=requested_by,
    )


def _rebased_onto_new_trunk(repo: _Repo, files: dict[str, bytes]) -> tuple[str, str]:
    """A reviewed branch that writes `files`, rebased onto a newer trunk.
    Returns (reviewed, trunk); the branch is checked out at the rebased head.
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    for name, contents in files.items():
        (repo.path / name).write_bytes(contents)
    repo.git("add", "-A")
    repo.git("commit", "-qm", "feature")
    reviewed = repo.head()
    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")
    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    return reviewed, trunk


def _amend(repo: _Repo, name: str, contents: bytes) -> str:
    (repo.path / name).write_bytes(contents)
    repo.git("commit", "-qa", "--amend", "--no-edit")
    return repo.head()


def test_rebase_onto_moved_trunk_is_proven(repo: _Repo, base_change_checks) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})

    assert _resolve([_trace(reviewed)], repo.head(), trunk) == reviewed
    assert len(base_change_checks) == 1


def test_clean_merge_of_trunk_is_proven(repo: _Repo, base_change_checks) -> None:
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("app.py", "x = 1\n")
    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")
    repo.git("checkout", "-q", "feature")
    repo.git("merge", "-q", "--no-ff", "-m", "merge main", trunk)

    assert _resolve([_trace(reviewed)], repo.head(), trunk) == reviewed


def test_restack_onto_a_grown_parent_branch_is_proven(
    repo: _Repo, base_change_checks
) -> None:
    """The downstack branch gets a new commit and the upstack PR is restacked
    onto it. The downstack branch was not rewritten, so the reviewed fork point
    is an ancestor of the new one."""
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "downstack")
    repo.commit("one.txt", "one\n")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("two.txt", "two\n")
    repo.git("checkout", "-q", "downstack")
    downstack_tip = repo.commit("three.txt", "three\n")
    repo.git("checkout", "-q", "upstack")
    repo.git("rebase", "-q", downstack_tip)

    assert _resolve([_trace(reviewed)], repo.head(), downstack_tip) == reviewed


def test_squashed_and_rebased_branch_with_the_same_tree_is_proven(
    repo: _Repo, base_change_checks
) -> None:
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "two\n")
    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")
    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    repo.git("reset", "-q", "--soft", trunk)
    repo.git("commit", "-qm", "squashed")

    assert _resolve([_trace(reviewed)], repo.head(), trunk) == reviewed


def test_reordered_commits_on_the_same_base_are_proven(
    repo: _Repo, base_change_checks
) -> None:
    base = repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    first = repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "two\n")
    repo.git("checkout", "-q", "--detach", base)
    repo.git("cherry-pick", reviewed)
    repo.git("cherry-pick", first)

    assert repo.head() != reviewed
    assert _resolve([_trace(reviewed)], repo.head(), base) == reviewed


@pytest.mark.parametrize(
    ("name", "reviewed_bytes", "head_bytes"),
    [
        ("app.py", b"def f():\n    return 1\n", b"def f():\n        return 1\n"),
        ("app.py", b"x = 1\n", b"x = 1 \n"),
        ("blob.bin", b"\x00\x01\x02", b"\x00\x01\x03"),
    ],
    ids=["indentation", "trailing-whitespace", "binary-bytes"],
)
def test_any_byte_change_is_not_proven(
    repo: _Repo, base_change_checks, name: str, reviewed_bytes: bytes, head_bytes: bytes
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {name: reviewed_bytes})
    head = _amend(repo, name, head_bytes)

    assert _resolve([_trace(reviewed)], head, trunk) is None
    assert base_change_checks == []


def test_file_mode_change_is_not_proven(repo: _Repo, base_change_checks) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"run.sh": b"echo hi\n"})
    repo.git("update-index", "--chmod=+x", "run.sh")
    repo.git("commit", "-q", "--amend", "--no-edit")

    assert _resolve([_trace(reviewed)], repo.head(), trunk) is None


def test_dropped_commit_is_not_proven(repo: _Repo, base_change_checks) -> None:
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "feature")
    repo.commit("one.txt", "one\n")
    reviewed = repo.commit("two.txt", "two\n")
    repo.git("checkout", "-q", "main")
    trunk = repo.commit("upstream.txt", "upstream\n")
    repo.git("checkout", "-q", "feature")
    repo.git("rebase", "-q", trunk)
    repo.git("reset", "-q", "--hard", "HEAD~1")

    assert _resolve([_trace(reviewed)], repo.head(), trunk) is None


def test_amended_content_is_not_proven(repo: _Repo, base_change_checks) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})
    head = _amend(repo, "app.py", b"x = 2\n")

    assert _resolve([_trace(reviewed)], head, trunk) is None


def test_one_line_conflict_resolution_is_not_proven(
    repo: _Repo, base_change_checks
) -> None:
    """Trunk and the branch change the same line; the restack resolves it.
    The replay conflicts, so the resolution is reviewed."""
    repo.commit("cfg.txt", "a\nb\nc\n")
    repo.git("checkout", "-qb", "feature")
    reviewed = repo.commit("cfg.txt", "a\nbranch\nc\n")
    repo.git("checkout", "-q", "main")
    trunk = repo.commit("cfg.txt", "a\ntrunk\nc\n")
    repo.git("checkout", "-q", "--detach", trunk)
    head = repo.commit("cfg.txt", "a\nbranch\nc\n", message="restack, keep branch")

    assert _resolve([_trace(reviewed)], head, trunk) is None


def _stack_whose_restack_restores_a_dropped_downstack_file(
    repo: _Repo, *, reword_downstack: bool
) -> tuple[str, str, str]:
    """The downstack commit is amended to drop `extra.txt`, and the upstack
    head, rebuilt on the new downstack tip, adds `extra.txt` back. The reviewer
    saw `extra.txt` as base history, so at head it is an unreviewed PR change.
    Returns (reviewed, head, new downstack tip).
    """
    repo.commit("base.txt", "base\n")
    repo.git("checkout", "-qb", "downstack")
    (repo.path / "extra.txt").write_text("extra\n", encoding="utf-8")
    repo.commit("one.txt", "one\n", message="downstack")
    repo.git("checkout", "-qb", "upstack")
    reviewed = repo.commit("two.txt", "two\n")
    repo.git("checkout", "-q", "downstack")
    repo.git("rm", "-q", "extra.txt")
    if reword_downstack:
        repo.git("commit", "-q", "--amend", "-m", "downstack, reworded")
    else:
        repo.git("commit", "-q", "--amend", "--no-edit")
    downstack_tip = repo.head()
    repo.git("checkout", "-q", "--detach", downstack_tip)
    (repo.path / "extra.txt").write_text("extra\n", encoding="utf-8")
    head = repo.commit("two.txt", "two\n", message="upstack, restacked")
    return reviewed, head, downstack_tip


def test_rewritten_parent_branch_is_not_proven(repo: _Repo, base_change_checks) -> None:
    """The amended downstack commit keeps its author, date and subject, so the
    reviewed side has a rewritten twin on the base side: the fork is uncertain."""
    reviewed, head, base = _stack_whose_restack_restores_a_dropped_downstack_file(
        repo, reword_downstack=False
    )

    assert _resolve([_trace(reviewed)], head, base) is None


def test_reworded_rewrite_of_the_parent_branch_needs_the_base_change_check(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch
) -> None:
    """With a reworded downstack amend, git history alone cannot tell base
    history from PR changes: the tree replay matches. GitHub's record of the
    base branch force-push is what keeps this from being skipped."""
    reviewed, head, base = _stack_whose_restack_restores_a_dropped_downstack_file(
        repo, reword_downstack=True
    )
    monkeypatch.setattr(
        fetch_pr_metadata, "_base_changed_since", lambda repo, pr, since: True
    )

    assert fetch_pr_metadata.head_tree_is_reviewed_replay(reviewed, head, base)
    assert _resolve([_trace(reviewed)], head, base) is None


def test_base_change_check_starts_before_the_reviewed_commit(
    repo: _Repo, base_change_checks
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})
    committed = int(repo.git("show", "-s", "--format=%ct", reviewed))

    assert _resolve([_trace(reviewed)], repo.head(), trunk) == reviewed
    assert base_change_checks == [
        datetime.datetime.fromtimestamp(committed, tz=datetime.UTC)
        - datetime.timedelta(hours=1)
    ]


@pytest.mark.parametrize(
    "error",
    [subprocess.CalledProcessError(1, ["gh"]), KeyError("data"), ValueError("bad")],
)
def test_unreadable_base_history_is_not_proven(
    repo: _Repo, monkeypatch: pytest.MonkeyPatch, error: Exception
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})

    def _fail(repo: str, pr_number: int, since: datetime.datetime) -> bool:
        raise error

    monkeypatch.setattr(fetch_pr_metadata, "_base_changed_since", _fail)

    assert _resolve([_trace(reviewed)], repo.head(), trunk) is None


def test_failed_replay_is_not_proven(
    repo: _Repo, base_change_checks, monkeypatch: pytest.MonkeyPatch
) -> None:
    """A git without `merge-tree --merge-base` exits non-zero."""
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})
    real_run = subprocess.run

    def _old_git(argv, *args, **kwargs):
        if list(argv[:2]) == ["git", "merge-tree"]:
            return subprocess.CompletedProcess(argv, 129, "", "usage: git merge-tree")
        return real_run(argv, *args, **kwargs)

    monkeypatch.setattr(subprocess, "run", _old_git)

    assert _resolve([_trace(reviewed)], repo.head(), trunk) is None


def test_git_error_is_not_proven(
    repo: _Repo, base_change_checks, monkeypatch: pytest.MonkeyPatch
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})

    def _broken(commit: str) -> str:
        raise subprocess.CalledProcessError(128, ["git", "rev-parse"])

    monkeypatch.setattr(fetch_pr_metadata, "_tree", _broken)

    assert _resolve([_trace(reviewed)], repo.head(), trunk) is None


def test_missing_or_unfetchable_baseline_is_not_proven(
    repo: _Repo, base_change_checks
) -> None:
    _, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})

    assert _resolve([], repo.head(), trunk) is None
    assert _resolve([_trace("f" * 40)], repo.head(), trunk) is None
    assert base_change_checks == []


def test_newest_trusted_state_is_the_baseline(repo: _Repo, base_change_checks) -> None:
    """A run that failed or was cancelled posts no state, so the newest posted
    state is the baseline; an older equivalent review does not count."""
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})
    newer_reviewed = _amend(repo, "app.py", b"x = 2\n")
    repo.git("checkout", "-q", "--detach", trunk)
    repo.git("cherry-pick", reviewed)
    head = repo.head()

    older = _trace(reviewed, day=1, source_id=1)
    newer = _trace(newer_reviewed, day=2, source_id=2)
    assert _resolve([older, newer], head, trunk) is None
    assert _resolve(
        [_trace(newer_reviewed, day=1), _trace(reviewed, day=2)], head, trunk
    )


def test_untrusted_newer_state_does_not_move_the_baseline(
    repo: _Repo, base_change_checks
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})
    reviews = [
        {
            "id": 1,
            "commit_id": reviewed,
            "submitted_at": "2026-06-01T00:00:00Z",
            "body": approve_pr.APPROVAL_BODY,
            "user": {"login": "faire-review[bot]"},
        },
        {
            "id": 2,
            "commit_id": "e" * 40,
            "submitted_at": "2026-06-10T00:00:00Z",
            "body": approve_pr.APPROVAL_BODY,
            "user": {"login": "attacker"},
        },
    ]
    traces = fetch_pr_metadata._self_review_traces(reviews, [])

    assert _resolve(traces, repo.head(), trunk) == reviewed


@pytest.mark.parametrize(
    ("run_mode", "requested_by"),
    [("local", None), ("production", "QuinnB73"), ("swarm", "QuinnB73")],
)
def test_manual_runs_are_always_reviewed(
    repo: _Repo, base_change_checks, run_mode: str, requested_by: str | None
) -> None:
    reviewed, trunk = _rebased_onto_new_trunk(repo, {"app.py": b"x = 1\n"})

    assert (
        _resolve(
            [_trace(reviewed)],
            repo.head(),
            trunk,
            run_mode=run_mode,
            requested_by=requested_by,
        )
        is None
    )
    assert base_change_checks == []


def _base_events_argv() -> tuple[str, ...]:
    return (
        "gh",
        "api",
        "graphql",
        "-F",
        "owner=Faire",
        "-F",
        "name=shared-eng",
        "-F",
        "number=519",
        "-f",
        f"query={fetch_pr_metadata._BASE_CHANGE_EVENTS_QUERY}",
    )


def _base_events(*created_at: str | None) -> str:
    nodes = [
        {"__typename": "BaseRefForcePushedEvent", "createdAt": ts} for ts in created_at
    ]
    return json.dumps(
        {"data": {"repository": {"pullRequest": {"timelineItems": {"nodes": nodes}}}}}
    )


@pytest.mark.parametrize(
    ("events", "changed"),
    [
        ((), False),
        (("2026-06-01T00:00:00Z",), False),
        (("2026-06-01T00:00:00Z", "2026-06-10T00:00:00Z"), True),
        ((None,), True),
    ],
    ids=["no-events", "before", "after", "unreadable-time"],
)
def test_base_changed_since(fake_subprocess_run, events, changed) -> None:
    responses, _ = fake_subprocess_run
    responses[_base_events_argv()] = (0, _base_events(*events), "")
    since = datetime.datetime(2026, 6, 5, tzinfo=datetime.UTC)

    assert fetch_pr_metadata._base_changed_since("shared-eng", 519, since) is changed


def test_fetch_reports_a_proven_rebase(
    fake_subprocess_run, tmp_path, capsys, monkeypatch: pytest.MonkeyPatch
) -> None:
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    monkeypatch.setenv(fetch_pr_metadata.REQUESTED_BY_ENV, "  ")
    seen: dict = {}

    def _proven(traces, head_sha, pr_base_sha, **kwargs):
        seen.update(kwargs, head_sha=head_sha, pr_base_sha=pr_base_sha)
        return "ccc333"

    monkeypatch.setattr(fetch_pr_metadata, "resolve_rebase_of_reviewed", _proven)

    code, _, _, _, summary_out, _ = _run_main(tmp_path, ["--run-mode", "swarm"])

    assert code == 0
    assert seen == {
        "repo": "shared-eng",
        "pr_number": 519,
        "run_mode": "swarm",
        "requested_by": None,
        "head_sha": "bbb222",
        "pr_base_sha": "aaa111",
    }
    summary = json.loads(summary_out.read_text())
    assert summary["rebase_of_reviewed"] is True
    assert summary["rebase_of_reviewed_sha"] == "ccc333"
    out = json.loads(capsys.readouterr().out)
    assert out["rebase_of_reviewed"] is True
    assert out["rebase_of_reviewed_sha"] == "ccc333"
    assert out["already_reviewed"] is False


def test_fetch_passes_the_review_requester(
    fake_subprocess_run, tmp_path, monkeypatch: pytest.MonkeyPatch
) -> None:
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    monkeypatch.setenv(fetch_pr_metadata.REQUESTED_BY_ENV, "QuinnB73")
    seen: dict = {}

    def _record(traces, head_sha, pr_base_sha, **kwargs):
        seen.update(kwargs)
        return None

    monkeypatch.setattr(fetch_pr_metadata, "resolve_rebase_of_reviewed", _record)

    code, *_ = _run_main(tmp_path, ["--run-mode", "production"])

    assert code == 0
    assert seen["requested_by"] == "QuinnB73"


def test_same_head_run_never_checks_for_a_rebase(
    fake_subprocess_run, tmp_path, monkeypatch: pytest.MonkeyPatch
) -> None:
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        json.dumps(
            {
                "id": 1,
                "commit_id": "bbb222",
                "submitted_at": "2026-06-10T00:00:00Z",
                "body": approve_pr.APPROVAL_BODY,
                "user": {"login": "faire-review[bot]"},
            }
        )
        + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    def _unexpected(*args, **kwargs):
        raise AssertionError("same-head run checked for a rebase")

    monkeypatch.setattr(fetch_pr_metadata, "resolve_rebase_of_reviewed", _unexpected)

    code, _, _, _, summary_out, _ = _run_main(tmp_path, ["--run-mode", "production"])

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["rebase_of_reviewed"] is False
