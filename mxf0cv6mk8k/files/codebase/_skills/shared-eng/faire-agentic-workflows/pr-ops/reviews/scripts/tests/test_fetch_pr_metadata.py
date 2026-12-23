"""Tests for fetch_pr_metadata.py."""

from __future__ import annotations

import datetime
import json
import re
from pathlib import Path

import approve_pr
import comment_signature
import fetch_pr_metadata
import post_github_comments
import pytest
import summaries_artifact

_VIEW_FIELDS = (
    "number,title,author,state,url,body,baseRefName,baseRefOid,headRefName,"
    "headRefOid,changedFiles,additions,deletions,commits,"
    "isDraft,labels,headRepository,headRepositoryOwner"
)


def _default_view_json() -> str:
    return json.dumps(
        {
            "number": 519,
            "title": "feat(pr-ops): add minimal orchestrator",
            "author": {
                "login": "QuinnB73",
                "name": "Quinn Budan",
                "id": "x",
                "is_bot": False,
            },
            "state": "OPEN",
            "url": "https://github.com/Faire/shared-eng/pull/519",
            "body": "## Summary\n\nBody text",
            "baseRefName": "main",
            "baseRefOid": "aaa111",
            "headRefName": "quinn.branch",
            "headRefOid": "bbb222",
            "changedFiles": 2,
            "additions": 99,
            "deletions": 0,
            "commits": [{"oid": "c1"}, {"oid": "c2"}],
            "isDraft": False,
            "labels": [],
            "headRepository": {"id": "rid", "name": "shared-eng"},
            "headRepositoryOwner": {"id": "oid", "login": "Faire"},
        }
    )


_REVIEW_THREADS_ARGV = (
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
    f"query={fetch_pr_metadata._REVIEW_THREADS_QUERY}",
)


def _threads_response(
    threads: list[dict], *, has_next_page: bool = False, end_cursor: str | None = None
) -> str:
    return json.dumps(
        {
            "data": {
                "repository": {
                    "pullRequest": {
                        "reviewThreads": {
                            "pageInfo": {
                                "hasNextPage": has_next_page,
                                "endCursor": end_cursor,
                            },
                            "nodes": threads,
                        }
                    }
                }
            }
        }
    )


def _thread_comments_argv(thread_id: str, cursor: str) -> tuple[str, ...]:
    return (
        "gh",
        "api",
        "graphql",
        "-f",
        f"id={thread_id}",
        "-f",
        f"query={fetch_pr_metadata._THREAD_COMMENTS_QUERY}",
        "-f",
        f"endCursor={cursor}",
    )


def _thread_comments_response(
    comments: list[dict], *, has_next_page: bool = False, end_cursor: str | None = None
) -> str:
    return json.dumps(
        {
            "data": {
                "node": {
                    "comments": {
                        "pageInfo": {
                            "hasNextPage": has_next_page,
                            "endCursor": end_cursor,
                        },
                        "nodes": comments,
                    }
                }
            }
        }
    )


_ISSUE_COMMENTS_ARGV = (
    "gh",
    "api",
    "--paginate",
    "repos/Faire/shared-eng/issues/519/comments",
    "-q",
    ".[]",
)
_REVIEWS_ARGV = (
    "gh",
    "api",
    "--paginate",
    "repos/Faire/shared-eng/pulls/519/reviews",
    "-q",
    ".[]",
)

_PR_DIFF_ARGV = ("git", "-c", "core.quotePath=false", "diff", "aaa111...bbb222")
_PR_NAMES_ARGV = ("git", "diff", "-z", "--name-only", "aaa111...bbb222")


def _seed_pr_diff(responses, diff: str, names: str = "") -> None:
    responses[("git", "cat-file", "-e", "aaa111^{commit}")] = (0, "", "")
    responses[("git", "cat-file", "-e", "bbb222^{commit}")] = (0, "", "")
    responses[_PR_DIFF_ARGV] = (0, diff, "")
    responses[_PR_NAMES_ARGV] = (0, names, "")


def _seed_happy_responses(responses):
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (0, _default_view_json(), "")
    _seed_pr_diff(
        responses,
        "diff --git a/file b/file\n@@\n+hi\n",
        "b/file.txt\0a/file.txt\0",
    )
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    # No prior faire-review reviews by default -> no incremental anchor ->
    # the full-PR diff above is taken.
    responses[_REVIEWS_ARGV] = (0, "", "")


def _run_main(
    tmp_path: Path, extra_args: list[str] | None = None
) -> tuple[int, Path, Path, Path, Path, Path]:
    diff_out = tmp_path / "out" / "pr.diff"
    changed_out = tmp_path / "out" / "changed_files.txt"
    changed_lines_out = tmp_path / "out" / "changed_lines.json"
    summary_out = tmp_path / "out" / "pr_summary.json"
    comments_out = tmp_path / "out" / "pr_comments.json"
    argv = [
        "--repo",
        "shared-eng",
        "--pr-number",
        "519",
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
        *(extra_args or []),
    ]
    return (
        fetch_pr_metadata.main(argv),
        diff_out,
        changed_out,
        changed_lines_out,
        summary_out,
        comments_out,
    )


def test_writes_five_artifacts(fake_subprocess_run, tmp_path, capsys):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)

    code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
        _run_main(tmp_path)
    )

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert changed_out.read_text() == "a/file.txt\nb/file.txt\n"
    assert json.loads(changed_lines_out.read_text()) == {"files": {}, "deleted": {}}
    summary = json.loads(summary_out.read_text())
    assert summary["number"] == 519
    assert summary["title"] == "feat(pr-ops): add minimal orchestrator"
    assert summary["state"] == "OPEN"
    assert summary["base_ref"] == "main"
    assert summary["base_sha"] == "aaa111"
    # No prior review -> diff is computed against the true PR base.
    assert summary["review_base_sha"] == "aaa111"
    assert summary["already_reviewed"] is False
    assert summary["needs_reemission"] is False
    assert summary["same_head_reemit"] is None
    assert summary["head_ref"] == "quinn.branch"
    assert summary["head_sha"] == "bbb222"
    assert summary["changed_files_count"] == 2
    assert summary["additions"] == 99
    assert summary["deletions"] == 0
    assert summary["commit_count"] == 2
    assert summary["commit_shas"] == ["c1", "c2"]
    assert summary["is_draft"] is False
    assert summary["labels"] == []
    assert summary["head_repo_full_name"] == "Faire/shared-eng"
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["incremental_review"] is False
    assert stdout["review_base_sha"] == "aaa111"
    assert stdout["head_sha"] == "bbb222"
    comments = json.loads(comments_out.read_text())
    assert comments == {
        "review_comments": [],
        "issue_comments": [],
        "unresolved_gate": {"review_comments": [], "issue_comments": []},
        "dedup_pool": {"review_comments": [], "issue_comments": []},
        "stack_dedup_pool": {"source_prs": [], "review_comments": []},
    }
    # Stack dedup is opt-in; without `--stack-dedup on` nothing is looked up.
    assert stdout["stack_source_prs"] == 0
    assert stdout["stack_dedup_comments"] == 0


def test_creates_missing_output_dirs(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)

    deep = tmp_path / "a" / "b" / "c"
    assert not deep.exists()
    code = fetch_pr_metadata.main(
        [
            "--repo",
            "shared-eng",
            "--pr-number",
            "519",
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


def test_omitting_changed_lines_out_skips_artifact(fake_subprocess_run, tmp_path):
    """External/manual callers may omit --changed-lines-out."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)

    out = tmp_path / "out"
    code = fetch_pr_metadata.main(
        [
            "--repo",
            "shared-eng",
            "--pr-number",
            "519",
            "--diff-out",
            str(out / "pr.diff"),
            "--changed-files-out",
            str(out / "changed_files.txt"),
            "--summary-out",
            str(out / "pr_summary.json"),
            "--comments-out",
            str(out / "pr_comments.json"),
        ]
    )

    assert code == 0
    assert (out / "pr.diff").is_file()
    assert (out / "changed_files.txt").is_file()
    assert (out / "pr_summary.json").is_file()
    assert (out / "pr_comments.json").is_file()
    assert not (out / "changed_lines.json").exists()


def test_author_flattened_to_login(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["author"] == "QuinnB73"
    assert not isinstance(summary["author"], dict)


def test_null_body_preserved(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    view = json.loads(_default_view_json())
    view["body"] = None
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (0, json.dumps(view), "")
    _seed_pr_diff(responses, "")
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    responses[_REVIEWS_ARGV] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert "body" in summary
    assert summary["body"] is None


def test_fetched_at_is_utc_z(fake_subprocess_run, monkeypatch, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    monkeypatch.setattr(
        fetch_pr_metadata, "_utc_now_iso_z", lambda: "2026-04-21T18:42:10Z"
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["fetched_at"] == "2026-04-21T18:42:10Z"


def test_fetched_at_is_utc_z_format(fake_subprocess_run, tmp_path):
    """The real `_utc_now_iso_z` must emit the documented `YYYY-MM-DDTHH:MM:SSZ` shape."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert re.match(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$", summary["fetched_at"])


def test_gh_view_failure(fake_subprocess_run, caplog, tmp_path):
    responses, _ = fake_subprocess_run
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (1, "", "gh: PR not found")

    with caplog.at_level("ERROR"):
        code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
            _run_main(tmp_path)
        )

    assert code == 1
    assert any("PR not found" in r.message for r in caplog.records)
    assert not diff_out.exists()
    assert not changed_out.exists()
    assert not summary_out.exists()
    assert not comments_out.exists()


def test_git_diff_failure(fake_subprocess_run, caplog, tmp_path):
    responses, _ = fake_subprocess_run
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (0, _default_view_json(), "")
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    responses[_REVIEWS_ARGV] = (0, "", "")
    _seed_pr_diff(responses, "")
    responses[_PR_DIFF_ARGV] = (128, "", "fatal: bad revision")

    with caplog.at_level("ERROR"):
        code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
            _run_main(tmp_path)
        )

    assert code == 1
    assert any("bad revision" in r.message for r in caplog.records)
    # Must not write partial artifacts — view succeeded but diff failed before any write.
    assert not diff_out.exists()
    assert not changed_out.exists()
    assert not summary_out.exists()
    assert not comments_out.exists()


def test_gh_diff_source_needs_no_checkout(fake_subprocess_run, tmp_path):
    responses, calls = fake_subprocess_run
    view = json.loads(_default_view_json())
    view["files"] = [{"path": "b/file.txt"}, {"path": "a/file.txt"}]
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            f"{_VIEW_FIELDS},files",
        )
    ] = (0, json.dumps(view), "")
    responses[("gh", "pr", "diff", "519", "--repo", "Faire/shared-eng")] = (
        0,
        "diff --git a/file b/file\n@@\n+hi\n",
        "",
    )
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    responses[_REVIEWS_ARGV] = (0, "", "")

    code, diff_out, changed_out, *_ = _run_main(tmp_path, ["--diff-source", "gh"])

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert changed_out.read_text() == "a/file.txt\nb/file.txt\n"
    assert not any(argv[0] == "git" for argv in calls)


def test_review_comments_include_outdated_and_file_level(fake_subprocess_run, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    threads_payload = _threads_response(
        [
            (
                {
                    "subjectType": "LINE",
                    "comments": {
                        "nodes": [
                            {
                                "databaseId": 1,
                                "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r1",
                                "path": "src/a.py",
                                "line": 42,
                                "originalLine": 40,
                                "body": "active comment",
                                "outdated": False,
                                "author": {"login": "alice"},
                            }
                        ]
                    },
                }
            ),
            (
                {
                    "subjectType": "LINE",
                    "comments": {
                        "nodes": [
                            {
                                "databaseId": 2,
                                "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r2",
                                "path": "src/a.py",
                                "line": None,
                                "originalLine": 7,
                                "body": "outdated but still informative",
                                "outdated": True,
                                "author": {"login": "bob"},
                            }
                        ]
                    },
                }
            ),
            (
                {
                    "subjectType": "FILE",
                    "comments": {
                        "nodes": [
                            {
                                "databaseId": 3,
                                "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r3",
                                "path": "src/b.py",
                                "line": None,
                                "originalLine": None,
                                "body": "rename this file",
                                "outdated": False,
                                "author": {"login": "dave"},
                            }
                        ]
                    },
                }
            ),
        ]
    )
    issue_payload = json.dumps(
        {
            "id": 99,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-99",
            "body": "general note",
            "user": {"login": "carol"},
        }
    )
    responses[_REVIEW_THREADS_ARGV] = (0, threads_payload, "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, issue_payload + "\n", "")

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    comments = json.loads(comments_out.read_text())
    assert comments["review_comments"] == [
        {
            "id": 1,
            "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r1",
            "path": "src/a.py",
            "line": 42,
            "original_line": 40,
            "body": "active comment",
            "author": "alice",
            "author_is_bot": False,
            "outdated": False,
            "subject_type": "line",
            "is_resolved": False,
            "in_reply_to_id": None,
            "author_thumbs_down": False,
        },
        {
            "id": 2,
            "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r2",
            "path": "src/a.py",
            "line": None,
            "original_line": 7,
            "body": "outdated but still informative",
            "author": "bob",
            "author_is_bot": False,
            "outdated": True,
            "subject_type": "line",
            "is_resolved": False,
            "in_reply_to_id": None,
            "author_thumbs_down": False,
        },
        {
            "id": 3,
            "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r3",
            "path": "src/b.py",
            "line": None,
            "original_line": None,
            "body": "rename this file",
            "author": "dave",
            "author_is_bot": False,
            "outdated": False,
            "subject_type": "file",
            "is_resolved": False,
            "in_reply_to_id": None,
            "author_thumbs_down": False,
        },
    ]
    assert comments["issue_comments"] == [
        {
            "id": 99,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-99",
            "body": "general note",
            "author": "carol",
            "author_is_bot": False,
        }
    ]
    # The gate slice is the same comments plus the `blocking_eligible` flag;
    # with no PR author supplied nothing is flagged non-blocking.
    assert comments["unresolved_gate"]["review_comments"] == [
        {**c, "blocking_eligible": True} for c in comments["review_comments"]
    ]
    assert comments["unresolved_gate"]["issue_comments"] == [
        {**c, "blocking_eligible": True} for c in comments["issue_comments"]
    ]
    assert comments["dedup_pool"]["review_comments"] == comments["review_comments"]
    assert comments["dedup_pool"]["issue_comments"] == comments["issue_comments"]


def test_review_threads_query_uses_actor_fragment_for_reactor_login() -> None:
    """CREV-133: Reactor is a GraphQL union — bare `login` is invalid.

    Verified live against Faire/frontend#74802: `nodes { login }` errors with
    selectionMismatch; `nodes { ... on Actor { login } }` succeeds.
    Page sizes stay small because GitHub charges rate-limit points for
    max-possible connections: reviewThreads(50) × comments(25) costs 13
    points/call vs 101 for the earlier 100×100 shape, which exhausted the
    shared installation GraphQL pool. Every nested connection carries
    pageInfo so overflow is fetched, never silently dropped.
    """
    for query in (
        fetch_pr_metadata._REVIEW_THREADS_QUERY,
        fetch_pr_metadata._THREAD_COMMENTS_QUERY,
    ):
        assert "... on Actor { login }" in query
        assert "comments(first: 25, after: $endCursor)" in query or (
            "comments(first: 25)" in query
        )
        assert "reactors(first: 5)" in query
        assert "pageInfo { hasNextPage }" in query
        # Guard against regressing to the invalid bare-field selection.
        assert "nodes { login }" not in query
    assert (
        "reviewThreads(first: 50, after: $endCursor)"
        in fetch_pr_metadata._REVIEW_THREADS_QUERY
    )


def test_thread_comment_overflow_fetches_remaining_pages(fake_subprocess_run, tmp_path):
    """A thread longer than one comments page is completed via node(id:)
    follow-ups, so later replies (e.g. the latest resolution signal) are
    never silently dropped."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    first_page_comment = {
        "databaseId": 1,
        "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r1",
        "path": "src/a.py",
        "line": 42,
        "originalLine": 40,
        "body": "root finding",
        "outdated": False,
        "author": {"login": "alice"},
    }
    overflow_comment = {
        "databaseId": 2,
        "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r2",
        "path": "src/a.py",
        "line": 42,
        "originalLine": 40,
        "body": "latest reply: fixed in c3",
        "outdated": False,
        "author": {"login": "QuinnB73"},
    }
    responses[_REVIEW_THREADS_ARGV] = (
        0,
        _threads_response(
            [
                {
                    "id": "THREAD_1",
                    "subjectType": "LINE",
                    "isResolved": False,
                    "comments": {
                        "pageInfo": {"hasNextPage": True, "endCursor": "cur1"},
                        "nodes": [first_page_comment],
                    },
                }
            ]
        ),
        "",
    )
    responses[_thread_comments_argv("THREAD_1", "cur1")] = (
        0,
        _thread_comments_response([overflow_comment]),
        "",
    )

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    comments = json.loads(comments_out.read_text())["review_comments"]
    assert [c["id"] for c in comments] == [1, 2]
    assert comments[1]["body"] == "latest reply: fixed in c3"
    assert _thread_comments_argv("THREAD_1", "cur1") in calls


def test_reactor_overflow_refetches_full_reactions_over_rest(
    fake_subprocess_run, tmp_path
):
    """When a reaction group reports another reactor page, the full reactor
    set is refetched over REST so the PR author's 👎 beyond the first page
    still dismisses the comment."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEW_THREADS_ARGV] = (
        0,
        _threads_response(
            [
                {
                    "id": "THREAD_1",
                    "subjectType": "LINE",
                    "isResolved": False,
                    "comments": {
                        "pageInfo": {"hasNextPage": False, "endCursor": None},
                        "nodes": [
                            {
                                "databaseId": 5,
                                "url": "https://github.com/Faire/shared-eng/pull/519#discussion_r5",
                                "path": "src/a.py",
                                "line": 1,
                                "originalLine": 1,
                                "body": "finding",
                                "outdated": False,
                                "author": {"login": "faire-review[bot]"},
                                "reactionGroups": [
                                    {
                                        "content": "THUMBS_DOWN",
                                        "reactors": {
                                            "pageInfo": {"hasNextPage": True},
                                            "nodes": [{"login": "faire-review[bot]"}],
                                        },
                                    }
                                ],
                            }
                        ],
                    },
                }
            ]
        ),
        "",
    )
    reactions_argv = (
        "gh",
        "api",
        "--paginate",
        "repos/Faire/shared-eng/pulls/comments/5/reactions",
        "-q",
        ".[]",
    )
    responses[reactions_argv] = (
        0,
        "\n".join(
            [
                json.dumps({"content": "-1", "user": {"login": "faire-review[bot]"}}),
                json.dumps({"content": "-1", "user": {"login": "QuinnB73"}}),
                json.dumps({"content": "+1", "user": {"login": "carol"}}),
            ]
        )
        + "\n",
        "",
    )

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    assert reactions_argv in calls
    comment = json.loads(comments_out.read_text())["review_comments"][0]
    # PR author (QuinnB73) 👎 was beyond the truncated GraphQL page; the REST
    # refetch restores it, so the dismissal signal is preserved.
    assert comment["author_thumbs_down"] is True


def test_build_comments_keeps_resolved_for_dedup_excludes_from_gate() -> None:
    """CREV-133: resolved Codex root+replies stay in review_comments for dedup
    metadata but are omitted from unresolved_gate."""
    threads = [
        {
            "isResolved": True,
            "subjectType": "LINE",
            "comments": {
                "nodes": [
                    {
                        "databaseId": 10,
                        "url": "https://github.com/Faire/frontend/pull/74802#discussion_r10",
                        "path": "src/a.ts",
                        "line": 5,
                        "originalLine": 5,
                        "body": "Codex concern",
                        "outdated": False,
                        "author": {"login": "chatgpt-codex-connector[bot]"},
                        "replyTo": None,
                        "reactionGroups": [
                            {
                                "content": "THUMBS_DOWN",
                                "reactors": {
                                    "nodes": [
                                        {"login": "faire-review[bot]"},
                                        {"login": "blairmcalpine"},
                                    ]
                                },
                            }
                        ],
                    },
                    {
                        "databaseId": 11,
                        "url": "https://github.com/Faire/frontend/pull/74802#discussion_r11",
                        "path": "src/a.ts",
                        "line": 5,
                        "originalLine": 5,
                        "body": "not concerned",
                        "outdated": False,
                        "author": {"login": "blairmcalpine"},
                        "replyTo": {"databaseId": 10},
                        "reactionGroups": [],
                    },
                ]
            },
        },
        {
            "isResolved": False,
            "subjectType": "LINE",
            "comments": {
                "nodes": [
                    {
                        "databaseId": 20,
                        "url": "https://github.com/Faire/frontend/pull/74802#discussion_r20",
                        "path": "src/b.ts",
                        "line": 8,
                        "originalLine": 8,
                        "body": "Still open Codex concern",
                        "outdated": False,
                        "author": {"login": "chatgpt-codex-connector[bot]"},
                        "replyTo": None,
                        "reactionGroups": [
                            {
                                "content": "THUMBS_DOWN",
                                "reactors": {"nodes": [{"login": "faire-review[bot]"}]},
                            }
                        ],
                    }
                ]
            },
        },
    ]

    result = fetch_pr_metadata._build_comments(threads, [], pr_author="blairmcalpine")

    assert [c["id"] for c in result["review_comments"]] == [10, 11, 20]
    assert result["review_comments"][0]["is_resolved"] is True
    assert result["review_comments"][0]["in_reply_to_id"] is None
    assert result["review_comments"][0]["author_thumbs_down"] is True
    assert result["review_comments"][1]["is_resolved"] is True
    assert result["review_comments"][1]["in_reply_to_id"] == 10
    assert result["review_comments"][2]["is_resolved"] is False
    # Bot-seeded 👎 alone must not set author_thumbs_down.
    assert result["review_comments"][2]["author_thumbs_down"] is False
    # Gate input excludes the resolved thread (root + reply) but keeps open Codex.
    assert [c["id"] for c in result["unresolved_gate"]["review_comments"]] == [20]


def test_build_comments_marks_deleted_side_threads() -> None:
    """Dedup needs to know a comment's line counts the pre-PR file."""

    def thread(cid: int, side: str | None) -> dict:
        t: dict = {
            "isResolved": False,
            "subjectType": "LINE",
            "comments": {
                "nodes": [
                    {
                        "databaseId": cid,
                        "path": "src/a.py",
                        "line": 101,
                        "body": "removed guard",
                        "author": {"login": "faire-review"},
                        "reactionGroups": [],
                    }
                ]
            },
        }
        if side is not None:
            t["diffSide"] = side
        return t

    result = fetch_pr_metadata._build_comments(
        [thread(1, "LEFT"), thread(2, "RIGHT"), thread(3, None)], []
    )

    sides = {c["id"]: c.get("side") for c in result["review_comments"]}
    assert sides == {1: "LEFT", 2: None, 3: None}


def test_build_comments_excludes_faire_review_summary_comments() -> None:
    marker = summaries_artifact.SUMMARY_MARKER_PREFIX + "review-logic)"
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "a human note",
            "user": {"login": "carol"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-2",
            "body": f"PR overview\n\n{marker}\n",
            "user": {"login": "faire-review[bot]"},
        },
    ]

    result = fetch_pr_metadata._build_comments([], issue_comments)

    # The summary comment is dropped so it can never contaminate dedup; the
    # human comment is kept.
    assert result["issue_comments"] == [
        {
            "id": 1,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "a human note",
            "author": "carol",
            "author_is_bot": False,
        }
    ]


def test_writes_prior_summaries_when_requested(
    fake_subprocess_run, tmp_path, monkeypatch
) -> None:
    """The current text of each skill's summary comment is handed to the
    next round so it can merge into it instead of restating it."""
    monkeypatch.delenv(comment_signature.SECRET_ENV, raising=False)
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    summary_body = summaries_artifact.plan_summary_comment(
        [],
        skill_id="data-pr-review",
        summary="### 🟢 Fine as-is\n1. [CLAIM] ok",
        head_sha="bbb222",
    ).body
    responses[_ISSUE_COMMENTS_ARGV] = (
        0,
        "\n".join(
            json.dumps(c)
            for c in [
                {
                    "id": 7,
                    "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-7",
                    "body": summary_body,
                    "user": {"login": "faire-review[bot]"},
                    "updated_at": "2026-10-06T06:37:22Z",
                },
                {
                    "id": 8,
                    "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-8",
                    "body": "a human note",
                    "user": {"login": "carol"},
                },
            ]
        )
        + "\n",
        "",
    )
    prior_out = tmp_path / "out" / "prior_summaries.json"

    code, _, _, _, _, comments_out = _run_main(
        tmp_path, ["--prior-summaries-out", str(prior_out)]
    )

    assert code == 0
    assert json.loads(prior_out.read_text()) == {
        "summaries": [
            {
                "skill_id": "data-pr-review",
                "summary": "### 🟢 Fine as-is\n1. [CLAIM] ok",
                "comment_id": 7,
                "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-7",
            }
        ]
    }
    # The summary comment still stays out of the comments dedup and the gate read.
    assert [
        c["id"] for c in json.loads(comments_out.read_text())["issue_comments"]
    ] == [8]


def test_build_comments_excludes_linear_bot_comments() -> None:
    """CREV-103: Linear bot chatter must not reach approval gating.

    Author-only: a human comment that mentions parent-ticket completeness is
    kept so mixed review feedback is not silently dropped.
    """
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Please add a null check in FooService.",
            "user": {"login": "carol"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-2",
            "body": "<!-- linear-linkback -->\n[CREV-103](https://linear.app/faire/issue/CREV-103)",
            "user": {"login": "linear-code[bot]"},
        },
        {
            "id": 3,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-3",
            "body": (
                "This PR has not completed the whole ticket — the parent "
                "issue still has open sub-issues."
            ),
            "user": {"login": "linear[bot]"},
        },
        {
            "id": 4,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-4",
            "body": (
                "This PR has not completed the whole ticket: the API "
                "endpoint still omits validation."
            ),
            "user": {"login": "carol"},
        },
    ]

    result = fetch_pr_metadata._build_comments([], issue_comments)

    assert result["issue_comments"] == [
        {
            "id": 1,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Please add a null check in FooService.",
            "author": "carol",
            "author_is_bot": False,
        },
        {
            "id": 4,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-4",
            "body": (
                "This PR has not completed the whole ticket: the API "
                "endpoint still omits validation."
            ),
            "author": "carol",
            "author_is_bot": False,
        },
    ]


def test_build_comments_excludes_codeless_impact_bot_comments() -> None:
    """CREV-329: Codeless/CLCI bot impact reports must not reach approval gating.

    Author-only: a human comment with similar CI impact wording is kept so mixed
    review feedback is not silently dropped.
    """
    clci_body = """<clci>

## :information_source: Codeless Tests

<details><summary><b>Changing 1 tables</b></summary>

* `dynamo.brand_catnav_node_image_staging`

</details>
"""
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Please add a null check in FooService.",
            "user": {"login": "carol"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/datascience/pull/61698#issuecomment-5274723097",
            "body": clci_body,
            "user": {"login": "github-actions[bot]"},
        },
        {
            "id": 3,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-3",
            "body": clci_body,
            "user": {"login": "carol"},
        },
        {
            "id": 4,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-4",
            "body": "CI failed: please fix the unit tests before merge.",
            "user": {"login": "github-actions[bot]"},
        },
    ]

    result = fetch_pr_metadata._build_comments([], issue_comments)

    assert result["issue_comments"] == [
        {
            "id": 1,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Please add a null check in FooService.",
            "author": "carol",
            "author_is_bot": False,
        },
        {
            "id": 3,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-3",
            "body": clci_body,
            "author": "carol",
            "author_is_bot": False,
        },
        {
            "id": 4,
            "url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-4",
            "body": "CI failed: please fix the unit tests before merge.",
            "author": "github-actions[bot]",
            "author_is_bot": False,
        },
    ]
    assert result["unresolved_gate"]["issue_comments"] == [
        {**c, "blocking_eligible": True} for c in result["issue_comments"]
    ]


def test_summary_carries_draft_labels_and_head_repo(fake_subprocess_run, tmp_path):
    """Swarm-mode contract: pr_summary.json must carry the fields swarm-mode
    posting (`post_swarm_task.py`) needs to decide cursor-vs-samurai routing
    and to populate the Cursor payload's `repo` field for cross-repo PRs."""
    responses, _ = fake_subprocess_run
    view = json.loads(_default_view_json())
    view["isDraft"] = True
    view["labels"] = [
        {"id": "1", "name": "autopilot", "description": "", "color": "ededed"},
        {"id": "2", "name": "cursor", "description": "", "color": "ededed"},
        # Defensive: malformed label entries must be silently filtered
        # rather than crashing the metadata fetch.
        {"id": "3", "description": "missing-name"},
    ]
    view["headRepository"] = {"id": "rid", "name": "fork-of-shared-eng"}
    view["headRepositoryOwner"] = {"id": "oid", "login": "external-contributor"}
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (0, json.dumps(view), "")
    _seed_pr_diff(responses, "")
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    responses[_REVIEWS_ARGV] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["is_draft"] is True
    assert summary["labels"] == ["autopilot", "cursor"]
    assert summary["head_repo_full_name"] == "external-contributor/fork-of-shared-eng"


def test_summary_head_repo_missing_when_unset(fake_subprocess_run, tmp_path):
    """Defensive: if `headRepository` is null (deleted fork branch, etc.),
    `head_repo_full_name` is None rather than a malformed string."""
    responses, _ = fake_subprocess_run
    view = json.loads(_default_view_json())
    view["headRepository"] = None
    view["headRepositoryOwner"] = None
    responses[
        (
            "gh",
            "pr",
            "view",
            "519",
            "--repo",
            "Faire/shared-eng",
            "--json",
            _VIEW_FIELDS,
        )
    ] = (0, json.dumps(view), "")
    _seed_pr_diff(responses, "")
    responses[_REVIEW_THREADS_ARGV] = (0, _threads_response([]), "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, "", "")
    responses[_REVIEWS_ARGV] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["head_repo_full_name"] is None


def test_gh_review_threads_failure(fake_subprocess_run, caplog, tmp_path):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEW_THREADS_ARGV] = (1, "", "gh: forbidden")

    with caplog.at_level("ERROR"):
        code, diff_out, changed_out, changed_lines_out, summary_out, comments_out = (
            _run_main(tmp_path)
        )

    assert code == 1
    assert any("forbidden" in r.message for r in caplog.records)
    # All gh calls run before any writes, so a comments failure must leave
    # the filesystem untouched.
    assert not diff_out.exists()
    assert not changed_out.exists()
    assert not summary_out.exists()
    assert not comments_out.exists()


# ----- incremental review (changes since faire-review's last review) --------

# A two-hunk PR diff (the authoritative `git diff base...head`). Post-image `+` lines:
# src/app.py -> {10, 11} (early hunk) and {51, 52} (late hunk).
_PR_DIFF = (
    "diff --git a/src/app.py b/src/app.py\n"
    "index 1111111..2222222 100644\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -9,2 +9,3 @@ def early():\n"
    " ctx9\n"
    "+new10\n"
    "+new11\n"
    "@@ -49,1 +50,3 @@ def late():\n"
    " ctx50\n"
    "+new51\n"
    "+new52\n"
)
# Only the late hunk changed since the last review (`git diff <base>..head`):
# post-image `+` lines src/app.py -> {51, 52}.
_INCREMENTAL_LATE_ONLY = (
    "diff --git a/src/app.py b/src/app.py\n"
    "index 3333333..2222222 100644\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -49,1 +50,3 @@ def late():\n"
    " ctx50\n"
    "+new51\n"
    "+new52\n"
)
# The PR diff narrowed to the late hunk (early hunk dropped — unchanged since
# the last review).
_EXPECTED_LATE_HUNK = (
    "diff --git a/src/app.py b/src/app.py\n"
    "index 1111111..2222222 100644\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -49,1 +50,3 @@ def late():\n"
    " ctx50\n"
    "+new51\n"
    "+new52\n"
)

# The `-U0` diff since the last review for `_INCREMENTAL_LATE_ONLY`: the late
# lines were inserted, every other line is unchanged.
_INCREMENTAL_LATE_ONLY_U0 = (
    "diff --git a/src/app.py b/src/app.py\n"
    "index 3333333..2222222 100644\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -50,0 +51,2 @@ def late():\n"
    "+new51\n"
    "+new52\n"
)
# The PR diff as reviewed (`merge-base(reviewed, PR base)..reviewed`): only the
# early hunk existed then, so its lines {10, 11} were already PR changes.
_REVIEWED_PR_DIFF = (
    "diff --git a/src/app.py b/src/app.py\n"
    "index 1111111..3333333 100644\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -9,1 +9,3 @@ def early():\n"
    " ctx9\n"
    "+new10\n"
    "+new11\n"
)


def _signatures_argv(rev_range: str) -> tuple[str, ...]:
    return (
        "git",
        "log",
        "--no-merges",
        "--format=%H%x00%ae%x00%at%x00%s",
        rev_range,
    )


def _seed_review_scope(
    responses,
    reviewed: str = "rev_old",
    *,
    u0_diff: str = _INCREMENTAL_LATE_ONLY_U0,
    reviewed_pr_diff: str = _REVIEWED_PR_DIFF,
    fork: str | None = "fork0",
) -> None:
    """Seed the git calls `_replay_onto_current_base` and
    `_pr_lines_new_since_review` make for an anchor at `reviewed`: the PR base
    `aaa111` is present, the reviewed PR forked at `fork` (None: no merge
    base), and its diffs as reviewed and since review. Unless a test seeded
    another fork point for head, head forks at `fork` too: the base did not
    move, so there is no replay.
    """
    responses[("git", "cat-file", "-e", "aaa111^{commit}")] = (0, "", "")
    responses[("git", "merge-base", reviewed, "aaa111")] = (
        (0, f"{fork}\n", "") if fork else (1, "", "")
    )
    responses.setdefault(
        ("git", "merge-base", "aaa111", "bbb222"),
        (0, f"{fork}\n", "") if fork else (1, "", ""),
    )
    # No base commit was rewritten since the review.
    responses[_signatures_argv(f"{fork}..aaa111")] = (0, "", "")
    responses[("git", "diff", f"{fork}..{reviewed}")] = (0, reviewed_pr_diff, "")
    responses[("git", "diff", "--no-renames", "-U0", f"{reviewed}..bbb222")] = (
        0,
        u0_diff,
        "",
    )


def _bot_review(
    *,
    commit_id,
    body,
    submitted_at="2026-06-10T00:00:00Z",
    state: str | None = None,
    review_id: int = 9001,
):
    """A `/pulls/{pr}/reviews` entry authored by the faire-review App.

    Defaults `state` from the body signature to match real GitHub payloads:
    APPROVAL_BODY → APPROVED, BULK_REVIEW_BODY → COMMENTED. Pass `state`
    explicitly for DISMISSED / missing-state cases. Signed bodies (HMAC
    trailer) still count as the unsigned prefix.
    """
    if state is None:
        unsigned = comment_signature.canonical_unsigned(body)
        state = "APPROVED" if unsigned == approve_pr.APPROVAL_BODY else "COMMENTED"
    return json.dumps(
        {
            "id": review_id,
            "commit_id": commit_id,
            "submitted_at": submitted_at,
            "state": state,
            "body": body,
            "html_url": (
                f"https://github.com/Faire/shared-eng/pull/519#pullrequestreview-"
                f"{review_id}"
            ),
            "user": {"login": "faire-review[bot]"},
        }
    )


def test_incremental_review_intersects_with_pr_diff(
    fake_subprocess_run, tmp_path, capsys
):
    """A prior faire-review APPROVE review anchors the diff to its commit_id, and
    the reviewed diff is the PR diff narrowed to the hunks changed since then."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses)
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, diff_out, changed_out, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    # Only the late hunk (changed since the last review) survives; the early
    # hunk — part of the PR but unchanged since then — is dropped.
    assert diff_out.read_text() == _EXPECTED_LATE_HUNK
    assert changed_out.read_text() == "src/app.py\n"
    # True incremental lines only — not every `+` that happens to sit in the
    # retained hunk (here late-hunk lines match exactly).
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {"src/app.py": [51, 52]},
        "deleted": {},
    }
    summary = json.loads(summary_out.read_text())
    assert summary["base_sha"] == "aaa111"  # true PR base preserved
    assert summary["review_base_sha"] == "rev_old"
    # The reviewer prompts gate their incremental-round context on these.
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["incremental_review"] is True
    assert stdout["review_base_sha"] == "rev_old"
    assert stdout["review_base_on_old_base"] is False
    assert stdout["review_scope_full_pr"] is False
    assert stdout["head_sha"] == "bbb222"


def test_incremental_review_keeps_pr_lines_that_were_not_pr_changes_at_review(
    fake_subprocess_run, tmp_path
):
    """A PR line whose text is unchanged since the review, but that was not a
    PR change then (a restack wrote back text trunk had changed), is in scope
    even though `review_base..head` does not show it.
    """
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    # Only line 11 was a PR change at the review; line 10 matched the base then.
    _seed_review_scope(
        responses,
        reviewed_pr_diff=_REVIEWED_PR_DIFF.replace(
            "@@ -9,1 +9,3 @@ def early():\n ctx9\n+new10\n",
            "@@ -9,2 +9,3 @@ def early():\n ctx9\n new10\n",
        ),
    )
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, diff_out, _, changed_lines_out, _, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == _PR_DIFF
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {"src/app.py": [10, 51, 52]},
        "deleted": {},
    }


def test_incremental_review_without_a_reviewed_fork_point_keeps_every_pr_line(
    fake_subprocess_run, tmp_path, caplog
):
    """With no merge base between the reviewed commit and the PR base, there is
    no PR-as-reviewed to compare with, so every PR line stays in scope rather
    than risk missing one.
    """
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses, fork=None)
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == _PR_DIFF
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {"src/app.py": [10, 11, 51, 52]},
        "deleted": {},
    }
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "rev_old"
    assert summary["review_scope_full_pr"] is True
    # Without a fork point the base cannot be checked either, so the prompts
    # do not send agents to files at the reviewed commit.
    assert summary["review_base_on_old_base"] is True
    # The fallback is not silent.
    assert "No fork point for reviewed commit rev_old" in caplog.text
    assert "this incremental round reviews the full PR" in caplog.text


def test_findings_review_signature_anchors_incremental(fake_subprocess_run, tmp_path):
    """A COMMENT review carrying findings is also a valid anchor."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=post_github_comments.BULK_REVIEW_BODY)
        + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses)
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == _EXPECTED_LATE_HUNK
    assert json.loads(summary_out.read_text())["review_base_sha"] == "rev_old"


def test_unfetchable_orphaned_anchor_falls_back_to_full_pr_diff(
    fake_subprocess_run, tmp_path
):
    """If the last-reviewed commit was force-pushed away and can't be fetched,
    rebase-aware resolution can't run, so we fall back to the full PR diff."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_gone", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_gone", "bbb222")] = (
        1,
        "",
        "",
    )
    responses[("git", "cat-file", "-e", "rev_gone^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "rev_gone")] = (1, "", "fatal")

    code, diff_out, changed_out, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert changed_out.read_text() == "a/file.txt\nb/file.txt\n"
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "aaa111"
    assert _PR_DIFF_ARGV in calls


def _seed_rebase_walk(
    responses,
    *,
    reviewed: str = "",
    current: str = "",
    merges: str = "",
) -> None:
    """Seed the git calls `_rebase_aware_base` makes for the default PR fixture.

    The last-reviewed commit `rev_old` is orphaned (not an ancestor of head
    `bbb222`) and forked at `mb000`; the PR's own commits start at `prbase0`,
    the merge base of the PR's base SHA `aaa111` with head. `reviewed` and
    `current` are the `rev-list` outputs for the two patch-id walks, `merges`
    for the merge probe over the PR's own range.
    """
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (1, "", "")
    responses[("git", "cat-file", "-e", "rev_old^{commit}")] = (0, "", "")
    responses[("git", "cat-file", "-e", "aaa111^{commit}")] = (0, "", "")
    responses[("git", "merge-base", "aaa111", "bbb222")] = (0, "prbase0\n", "")
    responses[("git", "merge-base", "rev_old", "bbb222")] = (0, "mb000\n", "")
    responses[("git", "rev-list", "--min-parents=2", "prbase0..bbb222")] = (
        0,
        merges,
        "",
    )
    responses[("git", "rev-list", "--no-merges", "mb000..rev_old", "^prbase0")] = (
        0,
        reviewed,
        "",
    )
    responses[("git", "rev-list", "--no-merges", "prbase0..bbb222")] = (
        0,
        current,
        "",
    )


_REPLAY_ARGV = (
    "git",
    "merge-tree",
    "--write-tree",
    "--merge-base=fork0",
    "prbase0",
    "rev_old",
)
_COMMIT_TREE_ARGV = (
    "git",
    "-c",
    "user.name=Faire Review",
    "-c",
    "user.email=faire-review@invalid",
    "commit-tree",
    "tree000",
    "-p",
    "prbase0",
    "-m",
    "Faire Review: rev_old replayed onto prbase0",
)


def test_rebase_onto_a_moved_base_anchors_at_the_replayed_review(
    fake_subprocess_run, monkeypatch, tmp_path
):
    """When the restack also moved the base, the reviewed changes are replayed
    onto the current base, and that local commit is the anchor, so the raw
    diff since the anchor carries no upstream changes.
    """
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(
        responses,
        reviewed="old1\nold2\n",
        current="new1\nnew2\n",
    )
    responses[("git", "merge-base", "rev_old", "aaa111")] = (0, "fork0\n", "")
    responses[_REPLAY_ARGV] = (0, "tree000\n", "")
    responses[_COMMIT_TREE_ARGV] = (0, "replay0\n", "")
    responses[("git", "diff", "replay0..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    responses[_signatures_argv("fork0..aaa111")] = (0, "", "")
    responses[("git", "merge-base", "replay0", "aaa111")] = (0, "prbase0\n", "")
    responses[_signatures_argv("prbase0..aaa111")] = (0, "", "")
    responses[("git", "diff", "prbase0..replay0")] = (0, _REVIEWED_PR_DIFF, "")
    responses[("git", "diff", "--no-renames", "-U0", "replay0..bbb222")] = (
        0,
        _INCREMENTAL_LATE_ONLY_U0,
        "",
    )
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_commit_patch_id",
        {"old1": "P1", "old2": "P2", "new1": "P1", "new2": "PNEW"}.get,
    )

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == _EXPECTED_LATE_HUNK
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {"src/app.py": [51, 52]},
        "deleted": {},
    }
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "replay0"
    assert summary["review_base_on_old_base"] is False
    assert ("git", "diff", "rev_old..bbb222") not in calls


def test_rebase_with_new_work_anchors_at_the_reviewed_commit(
    fake_subprocess_run, monkeypatch, tmp_path
):
    """After a restack with one new commit, patch-id finds new work and the diff
    is anchored at the reviewed commit, so only what changed since that tree is
    in scope."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(
        responses,
        reviewed="old1\nold2\n",
        current="new1\nnew2\n",
    )
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses)
    # The base moved (`fork0` -> `prbase0`) but the replay conflicts, so the
    # anchor stays the reviewed commit.
    responses[_REPLAY_ARGV] = (1, "tree000\n", "")
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )
    # new1 is a rebased copy of an already-reviewed patch (P1); new2 is novel.
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_commit_patch_id",
        {"old1": "P1", "old2": "P2", "new1": "P1", "new2": "PNEW"}.get,
    )

    code, diff_out, changed_out, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == _EXPECTED_LATE_HUNK
    assert changed_out.read_text() == "src/app.py\n"
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "rev_old"
    # The base moved and the replay failed: the reviewed commit is on the old
    # base, so the prompts must not send agents to its files.
    assert summary["review_base_on_old_base"] is True
    assert summary["review_scope_full_pr"] is False


def test_pure_restack_yields_empty_window(fake_subprocess_run, monkeypatch, tmp_path):
    """A restack where every commit is a rebased copy reviews an empty window
    (anchored at head) instead of re-reviewing the whole PR.

    Empty window alone must NOT set already_reviewed — head SHA differs from
    the prior reviewed commit, so the pipeline still proceeds.
    """
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(
        responses,
        reviewed="old1\nold2\n",
        current="new1\nnew2\n",
    )
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_commit_patch_id",
        {"old1": "P1", "old2": "P2", "new1": "P1", "new2": "P2"}.get,
    )

    code, diff_out, changed_out, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == ""
    assert changed_out.read_text() == "\n"
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "bbb222"
    assert summary["already_reviewed"] is False
    assert summary["needs_reemission"] is False
    assert summary["same_head_reemit"] is None


def test_merge_in_range_falls_back_to_full_pr_diff(fake_subprocess_run, tmp_path):
    """patch-id can't fingerprint merges, so a merge in the new range bails to
    the full PR diff rather than guessing."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(responses, merges="merge1\n")

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert json.loads(summary_out.read_text())["review_base_sha"] == "aaa111"
    assert _PR_DIFF_ARGV in calls


def test_restack_onto_moved_trunk_skips_upstream_commits(
    fake_subprocess_run, monkeypatch, tmp_path
):
    """CREV-403: a Graphite restack pulls trunk commits in below the PR's own
    commits, between `merge-base(rev_old, head)` and the PR's base. The walk
    starts at the PR's base, so those commits cannot anchor it and the restack
    is an empty window.
    """
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(
        responses,
        reviewed="old1\nold2\n",
        # Only the PR's own commits — `up1`/`up2` (trunk, pulled in by the
        # restack) are below `prbase0` and must never be walked.
        current="new1\nnew2\n",
    )
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_commit_patch_id",
        {
            "old1": "P1",
            "old2": "P2",
            "new1": "P1",
            "new2": "P2",
            "up1": "PUP1",
            "up2": "PUP2",
        }.get,
    )

    code, diff_out, changed_out, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == ""
    assert changed_out.read_text() == "\n"
    assert json.loads(summary_out.read_text())["review_base_sha"] == "bbb222"


def test_downstack_merge_commit_does_not_anchor_review(
    fake_subprocess_run, monkeypatch, tmp_path
):
    """CREV-403: when a downstack PR merges, the upstack PR is restacked onto a
    trunk that now carries the downstack squash commit. That commit's patch was
    never reviewed on this PR, but it is not this PR's work either — it is below
    the PR base, so it cannot anchor the review.
    """
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    _seed_rebase_walk(
        responses,
        # `old1` is the downstack commit: in the reviewed range, but part of
        # the base now, so `^prbase0` drops it from the fingerprints.
        reviewed="old2\n",
        current="new2\n",
    )
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")
    monkeypatch.setattr(
        fetch_pr_metadata,
        "_commit_patch_id",
        {"old2": "P2", "new2": "P2"}.get,
    )

    code, diff_out, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == ""
    assert json.loads(summary_out.read_text())["review_base_sha"] == "bbb222"


def test_unfetchable_pr_base_fails_the_run(fake_subprocess_run, tmp_path):
    """The PR diff is computed from the PR base, so without it there is nothing
    to review and the run fails rather than reviewing a guessed window."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (1, "", "")
    responses[("git", "cat-file", "-e", "rev_old^{commit}")] = (0, "", "")
    responses[("git", "cat-file", "-e", "aaa111^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "aaa111")] = (1, "", "fatal")

    code, diff_out, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 1
    assert not diff_out.exists()
    assert not summary_out.exists()
    assert _PR_DIFF_ARGV not in calls


def test_rev_list_excludes_are_appended_as_negative_refs(fake_subprocess_run):
    """`exclude` becomes `^<sha>` args so the walk drops commits the PR does not
    own (the base branch's pre-restack history)."""
    responses, _ = fake_subprocess_run
    responses[("git", "rev-list", "--no-merges", "mb..head", "^prbase")] = (
        0,
        "c1\nc2\n",
        "",
    )

    assert fetch_pr_metadata._rev_list("mb", "head", exclude=("prbase",)) == [
        "c1",
        "c2",
    ]


def test_commit_patch_id_pipes_diff_tree_to_patch_id(fake_subprocess_run):
    responses, _ = fake_subprocess_run
    responses[("git", "diff-tree", "-p", "--no-commit-id", "--no-color", "c1")] = (
        0,
        "diff --git a/f b/f\n@@ -1 +1 @@\n-a\n+b\n",
        "",
    )
    # --verbatim keeps whitespace significant (see _commit_patch_id).
    responses[("git", "patch-id", "--verbatim")] = (0, "PID123 c1\n", "")

    assert fetch_pr_metadata._commit_patch_id("c1") == "PID123"


def test_commit_patch_id_none_for_empty_diff(fake_subprocess_run):
    responses, _ = fake_subprocess_run
    responses[("git", "diff-tree", "-p", "--no-commit-id", "--no-color", "c1")] = (
        0,
        "",
        "",
    )

    assert fetch_pr_metadata._commit_patch_id("c1") is None


def test_resolve_incremental_base_returns_prev_when_ancestor(fake_subprocess_run):
    """Public entrypoint: a still-ancestral prior commit is the base directly."""
    responses, _ = fake_subprocess_run
    responses[("git", "merge-base", "--is-ancestor", "prev", "head")] = (0, "", "")

    assert fetch_pr_metadata.resolve_incremental_base("prev", "head") == "prev"


def test_resolve_incremental_base_none_when_unanchorable(fake_subprocess_run):
    """Public entrypoint: a non-ancestor commit that can't be fetched yields
    None (full-PR fallback) rather than raising."""
    responses, _ = fake_subprocess_run
    responses[("git", "merge-base", "--is-ancestor", "prev", "head")] = (1, "", "")
    responses[("git", "cat-file", "-e", "prev^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "prev")] = (1, "", "fatal")

    assert fetch_pr_metadata.resolve_incremental_base("prev", "head", "base") is None


def test_resolve_incremental_base_none_without_pr_base(fake_subprocess_run):
    """Public entrypoint: the rebase path needs the PR base to bound its walk,
    so a caller that omits one gets the full-PR fallback."""
    responses, calls = fake_subprocess_run
    responses[("git", "merge-base", "--is-ancestor", "prev", "head")] = (1, "", "")

    assert fetch_pr_metadata.resolve_incremental_base("prev", "head") is None
    assert ("git", "cat-file", "-e", "prev^{commit}") not in calls


def test_newest_trace_across_reviews_and_withhold_comment_wins(
    fake_subprocess_run, tmp_path
):
    """A withhold comment recording a newer SHA than an older findings review
    advances the anchor (covers withhold-only rounds)."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(
            commit_id="rev_old",
            body=post_github_comments.BULK_REVIEW_BODY,
            submitted_at="2026-06-01T00:00:00Z",
        )
        + "\n",
        "",
    )
    withhold = json.dumps(
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": approve_pr._blocked_external_body("rev_new", []),
            "user": {"login": "faire-review[bot]"},
            "updated_at": "2026-06-12T00:00:00Z",
        }
    )
    responses[_ISSUE_COMMENTS_ARGV] = (0, withhold + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "rev_new", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_new..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses, "rev_new")
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert json.loads(summary_out.read_text())["review_base_sha"] == "rev_new"


def test_foreign_review_is_not_used_as_anchor(fake_subprocess_run, tmp_path):
    """A human (or other-bot) review is not attributed to faire-review, so it
    never anchors the diff and no ancestor check is even attempted."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    human_review = json.dumps(
        {
            "commit_id": "human_rev",
            "submitted_at": "2026-06-10T00:00:00Z",
            "state": "APPROVED",
            "body": "LGTM!",
            "user": {"login": "some-human"},
        }
    )
    responses[_REVIEWS_ARGV] = (0, human_review + "\n", "")

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert json.loads(summary_out.read_text())["review_base_sha"] == "aaa111"
    assert ("git", "merge-base", "--is-ancestor", "human_rev", "bbb222") not in calls


def test_spoofed_review_body_by_non_bot_is_ignored(fake_subprocess_run, tmp_path):
    """Copying faire-review's review body isn't enough — a review by a non-bot
    author is not trusted as a trace, so it can't move the anchor."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    spoof = json.dumps(
        {
            "commit_id": "bbb222",
            "submitted_at": "2026-06-10T00:00:00Z",
            "body": approve_pr.APPROVAL_BODY,  # copied signature
            "user": {"login": "attacker"},
        }
    )
    responses[_REVIEWS_ARGV] = (0, spoof + "\n", "")

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    # No trusted trace -> full PR diff, not the spoofed empty window.
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert json.loads(summary_out.read_text())["review_base_sha"] == "aaa111"


def test_spoofed_withhold_marker_by_non_bot_is_ignored(fake_subprocess_run, tmp_path):
    """A non-bot comment carrying the withhold marker + a reviewed-sha for head
    must NOT anchor the review (which would drive an empty diff and an unearned
    approval). The author gate rejects it and we review the full PR."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    spoof = json.dumps(
        {
            "id": 7,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-7",
            "body": approve_pr._blocked_external_body("bbb222", []),  # head SHA
            "user": {"login": "attacker"},
            "updated_at": "2026-06-12T00:00:00Z",
        }
    )
    responses[_ISSUE_COMMENTS_ARGV] = (0, spoof + "\n", "")

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == "diff --git a/file b/file\n@@\n+hi\n"
    assert json.loads(summary_out.read_text())["review_base_sha"] == "aaa111"


def test_rerun_on_unchanged_head_newest_approval_is_noop(
    fake_subprocess_run, tmp_path, capsys
):
    """Same-head prior APPROVE that is the newest Faire Review state → no-op."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="bbb222", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    code, diff_out, changed_out, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert diff_out.read_text() == ""
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False
    assert summary["same_head_reemit"] is None
    assert json.loads(capsys.readouterr().out) == {
        "already_reviewed": True,
        "needs_reemission": False,
        "rebase_of_reviewed": False,
        "rebase_of_reviewed_sha": "",
        "incremental_review": True,
        "review_base_sha": "bbb222",
        "review_base_on_old_base": False,
        "review_scope_full_pr": False,
        "review_base_files_staged": 0,
        "review_base_files_skipped": 0,
        "pr_base_files_staged": 0,
        "pr_base_files_skipped": 0,
        "head_sha": "bbb222",
        "review_threads_cache_outcome": "disabled",
        "review_threads_cache_reason": "",
        "review_threads_cache_age_seconds": -1,
        "blocking_eligible_count": 0,
        "stack_source_prs": 0,
        "stack_dedup_comments": 0,
    }


def test_rerun_on_unchanged_head_newest_findings_is_noop(
    fake_subprocess_run, tmp_path, capsys
):
    """Same-head findings COMMENT that is newest overall → no-op (no models)."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="bbb222", body=post_github_comments.BULK_REVIEW_BODY)
        + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False
    assert summary["same_head_reemit"] is None


def test_same_head_older_than_newer_faire_review_needs_reemission(
    fake_subprocess_run, tmp_path, capsys
):
    """Head match older than a later Faire Review state on another SHA → reemit."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    older = _bot_review(
        commit_id="bbb222",
        body=post_github_comments.BULK_REVIEW_BODY,
        submitted_at="2026-06-01T00:00:00Z",
        review_id=1,
    )
    newer = _bot_review(
        commit_id="ccc333",
        body=approve_pr.APPROVAL_BODY,
        submitted_at="2026-06-10T00:00:00Z",
        review_id=2,
    )
    responses[_REVIEWS_ARGV] = (0, older + "\n" + newer + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "ccc333", "bbb222")] = (1, "", "")
    # Incremental base resolution for newest overall (ccc333) vs head bbb222 —
    # not an ancestor; fetch may fall back. Seed enough to succeed.
    responses[("git", "cat-file", "-e", "ccc333^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "ccc333")] = (1, "", "fatal")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is True
    assert summary["same_head_reemit"] == {
        "kind": "findings",
        "head_sha": "bbb222",
        "parent_url": "https://github.com/Faire/shared-eng/pull/519#pullrequestreview-1",
    }
    assert json.loads(capsys.readouterr().out) == {
        "already_reviewed": True,
        "needs_reemission": True,
        "rebase_of_reviewed": False,
        "rebase_of_reviewed_sha": "",
        "incremental_review": False,
        "review_base_sha": "aaa111",
        "review_base_on_old_base": False,
        "review_scope_full_pr": False,
        "review_base_files_staged": 0,
        "review_base_files_skipped": 0,
        "pr_base_files_staged": 0,
        "pr_base_files_skipped": 0,
        "head_sha": "bbb222",
        "review_threads_cache_outcome": "disabled",
        "review_threads_cache_reason": "",
        "review_threads_cache_age_seconds": -1,
        "blocking_eligible_count": 0,
        "stack_source_prs": 0,
        "stack_dedup_comments": 0,
    }


def test_reemit_comment_becomes_newest_matching_state_noop(
    fake_subprocess_run, tmp_path, capsys
):
    """After a reemit comment at head, next run treats it as newest → no-op."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    older_findings = _bot_review(
        commit_id="bbb222",
        body=post_github_comments.BULK_REVIEW_BODY,
        submitted_at="2026-06-01T00:00:00Z",
        review_id=1,
    )
    # Intermediate review on another SHA, then a reemit comment at head that is newest.
    mid = _bot_review(
        commit_id="ccc333",
        body=approve_pr.APPROVAL_BODY,
        submitted_at="2026-06-05T00:00:00Z",
        review_id=2,
    )
    reemit = json.dumps(
        {
            "id": 77,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-77",
            "body": (
                "🤖 *Faire Review (AI)* — findings for `bbb222` were reported in "
                "[previous](https://example.com).\n\n"
                f"{fetch_pr_metadata.REEMIT_MARKER}\n"
                f"{fetch_pr_metadata.REEMIT_KIND_PREFIX}findings)\n"
                f"{approve_pr.reviewed_sha_marker('bbb222')}\n"
            ),
            "user": {"login": "faire-review[bot]"},
            "created_at": "2026-06-10T00:00:00Z",
            "updated_at": "2026-06-10T00:00:00Z",
        }
    )
    responses[_REVIEWS_ARGV] = (0, older_findings + "\n" + mid + "\n", "")
    responses[_ISSUE_COMMENTS_ARGV] = (0, reemit + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False
    assert summary["same_head_reemit"] is None


def test_spoofed_approval_body_ignored(fake_subprocess_run, tmp_path, capsys):
    """Foreign author copying APPROVAL_BODY must not set already_reviewed."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    spoof = json.dumps(
        {
            "id": 9,
            "commit_id": "bbb222",
            "submitted_at": "2026-06-10T00:00:00Z",
            "state": "APPROVED",
            "body": approve_pr.APPROVAL_BODY,
            "html_url": "https://example.com/spoof",
            "user": {"login": "attacker"},
        }
    )
    responses[_REVIEWS_ARGV] = (0, spoof + "\n", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is False
    assert summary["needs_reemission"] is False
    assert json.loads(capsys.readouterr().out) == {
        "already_reviewed": False,
        "needs_reemission": False,
        "rebase_of_reviewed": False,
        "rebase_of_reviewed_sha": "",
        "incremental_review": False,
        "review_base_sha": "aaa111",
        "review_base_on_old_base": False,
        "review_scope_full_pr": False,
        "review_base_files_staged": 0,
        "review_base_files_skipped": 0,
        "pr_base_files_staged": 0,
        "pr_base_files_skipped": 0,
        "head_sha": "bbb222",
        "review_threads_cache_outcome": "disabled",
        "review_threads_cache_reason": "",
        "review_threads_cache_age_seconds": -1,
        "blocking_eligible_count": 0,
        "stack_source_prs": 0,
        "stack_dedup_comments": 0,
    }


def test_dismissed_same_head_approval_still_counts_as_reviewed_state(
    fake_subprocess_run, tmp_path, capsys
):
    """Dismissed approval is still a trusted historical approval state."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(
            commit_id="bbb222",
            body=approve_pr.APPROVAL_BODY,
            state="DISMISSED",
        )
        + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False


def test_incremental_new_head_does_not_mark_already_reviewed(
    fake_subprocess_run, tmp_path, capsys
):
    """Prior review at an ancestor SHA means new commits exist — proceed."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_LATE_ONLY, "")
    _seed_review_scope(responses)
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["review_base_sha"] == "rev_old"
    assert summary["already_reviewed"] is False
    assert summary["needs_reemission"] is False


def test_human_comment_does_not_trigger_reemission(
    fake_subprocess_run, tmp_path, capsys
):
    """Human comments alone never drive same-head / re-emission decisions."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(
            commit_id="bbb222",
            body=approve_pr.APPROVAL_BODY,
            submitted_at="2026-06-01T00:00:00Z",
        )
        + "\n",
        "",
    )
    human = json.dumps(
        {
            "id": 50,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-50",
            "body": "Please look again",
            "user": {"login": "human"},
            "created_at": "2026-06-10T00:00:00Z",
            "updated_at": "2026-06-10T00:00:00Z",
        }
    )
    responses[_ISSUE_COMMENTS_ARGV] = (0, human + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False


def test_withhold_older_than_newer_state_needs_reemission(
    fake_subprocess_run, tmp_path
):
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    older = json.dumps(
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": approve_pr._blocked_external_body("bbb222", []),
            "user": {"login": "faire-review[bot]"},
            "created_at": "2026-06-01T00:00:00Z",
            "updated_at": "2026-06-01T00:00:00Z",
        }
    )
    newer = json.dumps(
        {
            "id": 2,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-2",
            "body": approve_pr._blocked_external_body("ccc333", []),
            "user": {"login": "faire-review[bot]"},
            "created_at": "2026-06-10T00:00:00Z",
            "updated_at": "2026-06-10T00:00:00Z",
        }
    )
    responses[_ISSUE_COMMENTS_ARGV] = (0, older + "\n" + newer + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "ccc333", "bbb222")] = (1, "", "")
    responses[("git", "cat-file", "-e", "ccc333^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "ccc333")] = (1, "", "fatal")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is True
    assert summary["same_head_reemit"] == {
        "kind": "withhold",
        "head_sha": "bbb222",
        "parent_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
    }


_HMAC_SECRET = "test-hmac-secret-not-for-production"


def test_self_review_traces_unsigned_approval_ignored_when_secret_set(
    monkeypatch,
) -> None:
    """CREV-223: once the HMAC secret is configured, a public APPROVAL_BODY
    copy is not a trusted trace even from the faire-review App."""
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    review = json.loads(_bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY))
    assert fetch_pr_metadata._self_review_traces([review], []) == []


def test_self_review_traces_signed_findings_review_trusted(monkeypatch) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    signed = comment_signature.sign_body(
        post_github_comments.BULK_REVIEW_BODY, _HMAC_SECRET
    )
    review = json.loads(_bot_review(commit_id="rev_old", body=signed))
    traces = fetch_pr_metadata._self_review_traces([review], [])
    assert len(traces) == 1
    assert traces[0]["kind"] == "findings"


def test_self_review_traces_findings_review_with_summaries_trusted(monkeypatch) -> None:
    """CREL-423: a findings review carrying a folded-in summaries section
    (not just the bare `BULK_REVIEW_BODY`) must still resolve as a `findings`
    trace — same-head detection and incremental review base resolution depend
    on this classification."""
    from summaries_artifact import render_summaries_block

    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    block = render_summaries_block(
        [{"skill_id": "some-skill", "summary": "All good here."}]
    )
    signed = comment_signature.sign_body(
        post_github_comments.BULK_REVIEW_BODY + block, _HMAC_SECRET
    )
    review = json.loads(_bot_review(commit_id="rev_old", body=signed))
    traces = fetch_pr_metadata._self_review_traces([review], [])
    assert len(traces) == 1
    assert traces[0]["kind"] == "findings"


def test_self_review_traces_approval_with_summaries_trusted(monkeypatch) -> None:
    """CREL-423: an APPROVE review carrying a folded-in summaries section must
    still resolve as an `approval` trace."""
    from summaries_artifact import render_summaries_block

    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    block = render_summaries_block(
        [{"skill_id": "some-skill", "summary": "All good here."}]
    )
    signed = comment_signature.sign_body(approve_pr.APPROVAL_BODY + block, _HMAC_SECRET)
    review = json.loads(_bot_review(commit_id="rev_old", body=signed, state="APPROVED"))
    traces = fetch_pr_metadata._self_review_traces([review], [])
    assert len(traces) == 1
    assert traces[0]["kind"] == "approval"


def test_self_review_traces_tampered_body_ignored(monkeypatch) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    signed = comment_signature.sign_body(approve_pr.APPROVAL_BODY, _HMAC_SECRET)
    tampered = signed.replace("no findings", "plenty of findings")
    review = json.loads(_bot_review(commit_id="rev_old", body=tampered))
    assert fetch_pr_metadata._self_review_traces([review], []) == []


def test_self_review_traces_stripped_signature_ignored(monkeypatch) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    signed = comment_signature.sign_body(approve_pr.APPROVAL_BODY, _HMAC_SECRET)
    stripped = comment_signature.canonical_unsigned(signed)
    review = json.loads(_bot_review(commit_id="rev_old", body=stripped))
    assert fetch_pr_metadata._self_review_traces([review], []) == []


def test_self_review_traces_signed_withhold_trusted(monkeypatch) -> None:
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    body = approve_pr._blocked_external_body("rev_old", [])
    comment = {
        "id": 1,
        "body": body,
        "user": {"login": "faire-review[bot]"},
        "updated_at": "2026-06-10T00:00:00Z",
        "html_url": "https://example.com/c1",
    }
    traces = fetch_pr_metadata._self_review_traces([], [comment])
    assert len(traces) == 1
    assert traces[0]["sha"] == "rev_old"
    assert traces[0]["kind"] == "withhold"


def test_self_review_traces_tampered_withhold_sha_ignored(monkeypatch) -> None:
    """Editing the reviewed-SHA marker on a previously signed withhold fails
    verification, so it cannot advance the incremental-review anchor."""
    monkeypatch.setenv(comment_signature.SECRET_ENV, _HMAC_SECRET)
    signed = approve_pr._blocked_external_body("rev_old", [])
    tampered = signed.replace("rev_old", "bbb222")
    comment = {
        "id": 1,
        "body": tampered,
        "user": {"login": "faire-review[bot]"},
        "updated_at": "2026-06-10T00:00:00Z",
        "html_url": "https://example.com/c1",
    }
    assert fetch_pr_metadata._self_review_traces([], [comment]) == []


def test_resolve_same_head_decision_helpers() -> None:
    ts_old = datetime.datetime(2026, 6, 1, tzinfo=datetime.UTC)
    ts_new = datetime.datetime(2026, 6, 10, tzinfo=datetime.UTC)
    matching = {
        "timestamp": ts_old,
        "sha": "bbb222",
        "kind": "approval",
        "source": "review",
        "url": "https://example.com/r1",
        "source_id": 1,
    }
    newer_other = {
        "timestamp": ts_new,
        "sha": "ccc333",
        "kind": "findings",
        "source": "review",
        "url": "https://example.com/r2",
        "source_id": 2,
    }
    assert fetch_pr_metadata.resolve_same_head_decision([], "bbb222") == (
        False,
        False,
        None,
    )
    assert fetch_pr_metadata.resolve_same_head_decision([matching], "bbb222") == (
        True,
        False,
        None,
    )
    ar, nr, payload = fetch_pr_metadata.resolve_same_head_decision(
        [matching, newer_other], "bbb222"
    )
    assert (ar, nr) == (True, True)
    assert payload == {
        "kind": "approval",
        "head_sha": "bbb222",
        "parent_url": "https://example.com/r1",
    }


def test_trace_recency_key_breaks_timestamp_ties_deterministically() -> None:
    """Identical timestamps: source namespace, then source_id, then kind."""
    ts = datetime.datetime(2026, 6, 10, tzinfo=datetime.UTC)
    review_low = {
        "timestamp": ts,
        "sha": "aaa",
        "kind": "approval",
        "source": "review",
        "url": "https://example.com/r1",
        "source_id": 10,
    }
    review_high = {
        "timestamp": ts,
        "sha": "bbb",
        "kind": "findings",
        "source": "review",
        "url": "https://example.com/r2",
        "source_id": 20,
    }
    comment = {
        "timestamp": ts,
        "sha": "ccc",
        "kind": "withhold",
        "source": "issue_comment",
        "url": "https://example.com/c1",
        "source_id": 1,  # smaller ID, but issue_comment > review namespace
    }
    assert max([review_low, review_high], key=fetch_pr_metadata.trace_recency_key) == (
        review_high
    )
    assert (
        max([review_high, comment], key=fetch_pr_metadata.trace_recency_key) == comment
    )
    # Same source + same id: kind is the final discriminator.
    findings = {**review_high, "kind": "findings", "sha": "x"}
    approval = {**review_high, "kind": "approval", "sha": "y"}
    assert max([approval, findings], key=fetch_pr_metadata.trace_recency_key) == (
        findings
    )


def test_same_timestamp_tie_uses_identical_key_for_matching_and_overall() -> None:
    """Matching vs overall must share trace_recency_key — not timestamp alone."""
    ts = datetime.datetime(2026, 6, 10, tzinfo=datetime.UTC)
    matching = {
        "timestamp": ts,
        "sha": "headsha",
        "kind": "approval",
        "source": "review",
        "url": "https://example.com/match",
        "source_id": 5,
    }
    # Same timestamp, other SHA, higher source_id → wins overall on tie-break.
    newer_other = {
        "timestamp": ts,
        "sha": "othersha",
        "kind": "findings",
        "source": "review",
        "url": "https://example.com/other",
        "source_id": 99,
    }
    ar, nr, payload = fetch_pr_metadata.resolve_same_head_decision(
        [matching, newer_other], "headsha"
    )
    assert (ar, nr) == (True, True)
    assert payload == {
        "kind": "approval",
        "head_sha": "headsha",
        "parent_url": "https://example.com/match",
    }
    # Flip IDs: matching wins the tie → no-op.
    matching_wins = {**matching, "source_id": 100}
    other_loses = {**newer_other, "source_id": 1}
    ar2, nr2, payload2 = fetch_pr_metadata.resolve_same_head_decision(
        [matching_wins, other_loses], "headsha"
    )
    assert (ar2, nr2, payload2) == (True, False, None)


def test_same_numeric_id_across_namespaces_does_not_collide() -> None:
    """Review id=7 and comment id=7 must not compare as equal IDs."""
    ts = datetime.datetime(2026, 6, 10, tzinfo=datetime.UTC)
    review = {
        "timestamp": ts,
        "sha": "headsha",
        "kind": "approval",
        "source": "review",
        "url": "https://example.com/r7",
        "source_id": 7,
    }
    comment = {
        "timestamp": ts,
        "sha": "othersha",
        "kind": "withhold",
        "source": "issue_comment",
        "url": "https://example.com/c7",
        "source_id": 7,
    }
    # issue_comment namespace ranks above review → comment is newest overall.
    ar, nr, payload = fetch_pr_metadata.resolve_same_head_decision(
        [review, comment], "headsha"
    )
    assert (ar, nr) == (True, True)
    assert payload["parent_url"] == "https://example.com/r7"


def test_filter_diff_to_lines_keeps_only_intersecting_hunks():
    """Hunks whose added lines aren't in the keep-set are dropped."""
    filtered, files = fetch_pr_metadata._filter_diff_to_lines(
        _PR_DIFF, {"src/app.py": {51, 52}}
    )

    assert filtered == _EXPECTED_LATE_HUNK
    assert files == ["src/app.py"]


_PR_DELETION_DIFF = (
    "diff --git a/src/app.py b/src/app.py\n"
    "--- a/src/app.py\n"
    "+++ b/src/app.py\n"
    "@@ -10,4 +10,2 @@\n"
    " keep\n"
    "-guard()\n"
    "-abort()\n"
    " keep2\n"
    "diff --git a/infra/hooks.tf b/infra/hooks.tf\n"
    "deleted file mode 100644\n"
    "--- a/infra/hooks.tf\n"
    "+++ /dev/null\n"
    "@@ -1,2 +0,0 @@\n"
    '-module "webhook" {\n'
    "-}\n"
)


def test_filter_diff_to_lines_keeps_deletion_only_hunks():
    """A round that only deletes code still shows the reviewer what it deleted."""
    filtered, files = fetch_pr_metadata._filter_diff_to_lines(
        _PR_DELETION_DIFF, {}, {"infra/hooks.tf": {1}}
    )

    assert '-module "webhook" {\n' in filtered
    assert "-guard()" not in filtered
    assert files == ["infra/hooks.tf"]


def test_filter_diff_to_lines_excludes_upstream_and_reverts():
    """Changes that aren't part of the PR diff — upstream files merged into the
    branch, or lines reverted back to base — never appear, because the PR diff
    is the source and the keep-set only selects which of its hunks survive."""
    # An upstream-only file in the keep-set isn't in the PR diff -> nothing.
    filtered, files = fetch_pr_metadata._filter_diff_to_lines(
        _PR_DIFF, {"vendor/upstream.py": {3}}
    )
    assert filtered == ""
    assert files == []

    # A since-review change on a PR file at a line that's NOT a PR `+` line
    # (e.g. a revert to base content) selects no hunk.
    filtered, files = fetch_pr_metadata._filter_diff_to_lines(
        _PR_DIFF, {"src/app.py": {999}}
    )
    assert filtered == ""
    assert files == []


# Large original PR hunk (historical + lines 141-145 and later true incremental
# lines 207-211). A later 5-line edit intersects the same hunk, so
# `_filter_diff_to_lines` retains the whole hunk for reviewer context.
_LARGE_PR_HUNK = (
    "diff --git a/BrandPageGridLayoutFetcher.kt b/BrandPageGridLayoutFetcher.kt\n"
    "index 1111111..2222222 100644\n"
    "--- a/BrandPageGridLayoutFetcher.kt\n"
    "+++ b/BrandPageGridLayoutFetcher.kt\n"
    "@@ -140,0 +141,75 @@ class BrandPageGridLayoutFetcher {\n"
    "+hist141\n"
    "+hist142\n"
    "+hist143\n"
    "+hist144\n"
    "+hist145\n"
    "+ctx146\n"
    "+ctx147\n"
    "+ctx148\n"
    "+ctx149\n"
    "+ctx150\n"
    "+ctx151\n"
    "+ctx152\n"
    "+ctx153\n"
    "+ctx154\n"
    "+ctx155\n"
    "+ctx156\n"
    "+ctx157\n"
    "+ctx158\n"
    "+ctx159\n"
    "+ctx160\n"
    "+ctx161\n"
    "+ctx162\n"
    "+ctx163\n"
    "+ctx164\n"
    "+ctx165\n"
    "+ctx166\n"
    "+ctx167\n"
    "+ctx168\n"
    "+ctx169\n"
    "+ctx170\n"
    "+ctx171\n"
    "+ctx172\n"
    "+ctx173\n"
    "+ctx174\n"
    "+ctx175\n"
    "+ctx176\n"
    "+ctx177\n"
    "+ctx178\n"
    "+ctx179\n"
    "+ctx180\n"
    "+ctx181\n"
    "+ctx182\n"
    "+ctx183\n"
    "+ctx184\n"
    "+ctx185\n"
    "+ctx186\n"
    "+ctx187\n"
    "+ctx188\n"
    "+ctx189\n"
    "+ctx190\n"
    "+ctx191\n"
    "+ctx192\n"
    "+ctx193\n"
    "+ctx194\n"
    "+ctx195\n"
    "+ctx196\n"
    "+ctx197\n"
    "+ctx198\n"
    "+ctx199\n"
    "+ctx200\n"
    "+ctx201\n"
    "+ctx202\n"
    "+ctx203\n"
    "+ctx204\n"
    "+ctx205\n"
    "+ctx206\n"
    "+inc207\n"
    "+inc208\n"
    "+inc209\n"
    "+inc210\n"
    "+inc211\n"
    "+ctx212\n"
    "+ctx213\n"
    "+ctx214\n"
    "+ctx215\n"
)
_INCREMENTAL_FIVE_LINES = (
    "diff --git a/BrandPageGridLayoutFetcher.kt "
    "b/BrandPageGridLayoutFetcher.kt\n"
    "index 3333333..2222222 100644\n"
    "--- a/BrandPageGridLayoutFetcher.kt\n"
    "+++ b/BrandPageGridLayoutFetcher.kt\n"
    "@@ -206,0 +207,5 @@ class BrandPageGridLayoutFetcher {\n"
    "+inc207\n"
    "+inc208\n"
    "+inc209\n"
    "+inc210\n"
    "+inc211\n"
)


def test_incremental_changed_lines_excludes_historical_plus_in_retained_hunk(
    fake_subprocess_run, tmp_path
):
    """Regression: intersecting a large PR hunk must not widen validation lines.

    `_filter_diff_to_lines` may keep the whole hunk (including historical `+`
    lines 141-145) as reviewer context, but `changed_lines.json` must list only
    the true incremental additions (207-211).
    """
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="rev_old", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "rev_old", "bbb222")] = (0, "", "")
    responses[("git", "diff", "rev_old..bbb222")] = (0, _INCREMENTAL_FIVE_LINES, "")
    # Lines 141-210 were all PR changes at the review; `_INCREMENTAL_FIVE_LINES`
    # is already a `-U0` diff.
    _seed_review_scope(
        responses,
        u0_diff=_INCREMENTAL_FIVE_LINES,
        reviewed_pr_diff=(
            "diff --git a/BrandPageGridLayoutFetcher.kt "
            "b/BrandPageGridLayoutFetcher.kt\n"
            "--- a/BrandPageGridLayoutFetcher.kt\n"
            "+++ b/BrandPageGridLayoutFetcher.kt\n"
            "@@ -140,0 +141,70 @@\n" + "+old\n" * 70
        ),
    )
    responses[_PR_DIFF_ARGV] = (
        0,
        _LARGE_PR_HUNK,
        "",
    )

    code, diff_out, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert summary_out and json.loads(summary_out.read_text())["review_base_sha"] == (
        "rev_old"
    )
    # Context hunk retained (includes historical + lines).
    assert "+hist141\n" in diff_out.read_text()
    assert "+inc207\n" in diff_out.read_text()
    # Validation set is true incremental only.
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {
            "BrandPageGridLayoutFetcher.kt": [207, 208, 209, 210, 211],
        },
        "deleted": {},
    }


def test_full_review_changed_lines_match_entire_pr_diff(fake_subprocess_run, tmp_path):
    """No prior review anchor -> changed_lines.json mirrors the full PR diff."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_PR_DIFF_ARGV] = (
        0,
        _PR_DIFF,
        "",
    )

    code, _, _, changed_lines_out, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    assert json.loads(summary_out.read_text())["review_base_sha"] == "aaa111"
    assert json.loads(changed_lines_out.read_text()) == {
        "files": {"src/app.py": [10, 11, 51, 52]},
        "deleted": {},
    }


def _cache_file(cache_dir: Path) -> Path:
    return cache_dir / "review_threads_shared-eng_pr519.json"


def _probe_argv(since: str) -> tuple[str, ...]:
    return (
        "gh",
        "api",
        f"repos/Faire/shared-eng/pulls/519/comments"
        f"?since={since}&sort=updated&direction=desc&per_page=1",
        "-q",
        ".[].updated_at",
    )


def test_cache_cold_fetches_threads_and_writes_baseline(
    fake_subprocess_run, monkeypatch, tmp_path, capsys
):
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEW_THREADS_ARGV] = (
        0,
        _threads_response(
            [
                {
                    "subjectType": "LINE",
                    "isResolved": False,
                    "comments": {"nodes": [{"databaseId": 1, "body": "nit"}]},
                }
            ]
        ),
        "",
    )
    cache_dir = tmp_path / "cache"
    monkeypatch.setenv("FAIRE_REVIEW_CACHE_DIR", str(cache_dir))
    monkeypatch.setattr(
        fetch_pr_metadata, "_utc_now_iso_z", lambda: "2026-07-20T12:00:00Z"
    )

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    # Cold cache -> the GraphQL pager ran, the cheap probe did not.
    assert _REVIEW_THREADS_ARGV in calls
    assert not any(c[:2] == ("gh", "api") and "comments?since=" in c[2] for c in calls)
    written = json.loads(_cache_file(cache_dir).read_text())
    assert written["fetched_at"] == "2026-07-20T12:00:00Z"
    assert written["head_sha"] == "bbb222"
    assert len(written["threads"]) == 1
    # Downstream artifact is unchanged by caching.
    assert json.loads(comments_out.read_text())["review_comments"][0]["id"] == 1
    # The decision reaches stdout, where the orchestrator can surface it.
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["review_threads_cache_outcome"] == "refetch"
    assert stdout["review_threads_cache_reason"] == "no_cached_baseline"
    assert stdout["review_threads_cache_age_seconds"] == -1


def test_cache_warm_reuses_without_paging_graphql(
    fake_subprocess_run, monkeypatch, tmp_path, capsys
):
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    cache_dir = tmp_path / "cache"
    cache_dir.mkdir()
    _cache_file(cache_dir).write_text(
        json.dumps(
            {
                "version": 1,
                "head_sha": "oldsha",
                "fetched_at": "2026-07-20T11:55:00Z",
                "threads": [
                    {
                        "subjectType": "LINE",
                        "isResolved": False,
                        "comments": {"nodes": [{"databaseId": 7, "body": "cached"}]},
                    }
                ],
            }
        )
    )
    monkeypatch.setenv("FAIRE_REVIEW_CACHE_DIR", str(cache_dir))
    monkeypatch.setattr(
        fetch_pr_metadata, "_utc_now_iso_z", lambda: "2026-07-20T12:00:00Z"
    )
    # Cheap probe: no inline comment activity since the cache was written.
    responses[_probe_argv("2026-07-20T11:55:00Z")] = (0, "", "")

    code, _, _, _, _, comments_out = _run_main(tmp_path)

    assert code == 0
    assert _probe_argv("2026-07-20T11:55:00Z") in calls
    assert _REVIEW_THREADS_ARGV not in calls  # GraphQL pager skipped
    # Reused cached thread flows through the unchanged pipeline.
    assert json.loads(comments_out.read_text())["review_comments"][0]["id"] == 7
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["review_threads_cache_outcome"] == "reuse"
    assert stdout["review_threads_cache_reason"] == ""
    assert stdout["review_threads_cache_age_seconds"] == 300


def test_same_head_no_reemission_bypasses_thread_cache(
    fake_subprocess_run, monkeypatch, tmp_path, capsys
):
    """A resolved-without-comment thread is invisible to the cache's cheap
    probe (no new/edited comment). `check_unresolved_comments`/`approve_pr` run
    on this exact same-head path off `unresolved_gate`, so it must read
    authoritative thread state rather than reuse a stale, still-warm cache."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="bbb222", body=post_github_comments.BULK_REVIEW_BODY)
        + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")
    responses[_REVIEW_THREADS_ARGV] = (
        0,
        _threads_response(
            [
                {
                    "subjectType": "LINE",
                    "isResolved": True,
                    "comments": {"nodes": [{"databaseId": 1, "body": "nit"}]},
                }
            ]
        ),
        "",
    )
    cache_dir = tmp_path / "cache"
    cache_dir.mkdir()
    _cache_file(cache_dir).write_text(
        json.dumps(
            {
                "version": 1,
                "head_sha": "bbb222",
                "fetched_at": "2026-07-20T11:55:00Z",
                # Stale: the real thread (seeded above) is now resolved, but a
                # resolve-without-comment never touched this cached copy.
                "threads": [
                    {
                        "subjectType": "LINE",
                        "isResolved": False,
                        "comments": {"nodes": [{"databaseId": 1, "body": "nit"}]},
                    }
                ],
            }
        )
    )
    monkeypatch.setenv("FAIRE_REVIEW_CACHE_DIR", str(cache_dir))
    monkeypatch.setattr(
        fetch_pr_metadata, "_utc_now_iso_z", lambda: "2026-07-20T12:00:00Z"
    )

    code, _, _, _, summary_out, comments_out = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is False
    # Cache bypassed entirely: the GraphQL pager ran and the cheap probe never
    # fired (no probe call is seeded, so it would raise a KeyError if reached).
    assert _REVIEW_THREADS_ARGV in calls
    comments = json.loads(comments_out.read_text())
    assert comments["review_comments"][0]["is_resolved"] is True
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["review_threads_cache_outcome"] == "disabled"


def test_needs_reemission_still_uses_thread_cache(
    fake_subprocess_run, monkeypatch, tmp_path, capsys
):
    """The branch-away-and-back reemission path reposts a historical decision
    and never reads `unresolved_gate`, so the cache still applies there."""
    responses, calls = fake_subprocess_run
    _seed_happy_responses(responses)
    older = _bot_review(
        commit_id="bbb222",
        body=post_github_comments.BULK_REVIEW_BODY,
        submitted_at="2026-06-01T00:00:00Z",
        review_id=1,
    )
    newer = _bot_review(
        commit_id="ccc333",
        body=approve_pr.APPROVAL_BODY,
        submitted_at="2026-06-10T00:00:00Z",
        review_id=2,
    )
    responses[_REVIEWS_ARGV] = (0, older + "\n" + newer + "\n", "")
    responses[("git", "merge-base", "--is-ancestor", "ccc333", "bbb222")] = (1, "", "")
    responses[("git", "cat-file", "-e", "ccc333^{commit}")] = (1, "", "")
    responses[("git", "fetch", "--quiet", "origin", "ccc333")] = (1, "", "fatal")
    cache_dir = tmp_path / "cache"
    cache_dir.mkdir()
    _cache_file(cache_dir).write_text(
        json.dumps(
            {
                "version": 1,
                "head_sha": "bbb222",
                "fetched_at": "2026-07-20T11:55:00Z",
                "threads": [
                    {
                        "subjectType": "LINE",
                        "isResolved": False,
                        "comments": {"nodes": [{"databaseId": 7, "body": "cached"}]},
                    }
                ],
            }
        )
    )
    monkeypatch.setenv("FAIRE_REVIEW_CACHE_DIR", str(cache_dir))
    monkeypatch.setattr(
        fetch_pr_metadata, "_utc_now_iso_z", lambda: "2026-07-20T12:00:00Z"
    )
    responses[_probe_argv("2026-07-20T11:55:00Z")] = (0, "", "")

    code, _, _, _, summary_out, _ = _run_main(tmp_path)

    assert code == 0
    summary = json.loads(summary_out.read_text())
    assert summary["already_reviewed"] is True
    assert summary["needs_reemission"] is True
    assert _probe_argv("2026-07-20T11:55:00Z") in calls
    assert _REVIEW_THREADS_ARGV not in calls
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["review_threads_cache_outcome"] == "reuse"


def test_build_comments_excludes_advisory_skill_review_bot_comments() -> None:
    """CREV-377: shared-eng advisory Skill/Agent Review comments never block.

    Author + marker gated: a human comment quoting the same marker is kept.
    """
    advisory_body = (
        "<!-- skill-reviewer -->\n"
        "## Skill Review\n"
        "_Automated feedback — not required to merge._\n\n"
        "**1.** `SKILL.md:12` — description could be tighter\n"
    )
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Please add a null check in FooService.",
            "user": {"login": "carol"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-2",
            "body": advisory_body,
            "user": {"login": "github-actions[bot]"},
        },
        {
            "id": 3,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-3",
            "body": advisory_body,
            "user": {"login": "carol"},
        },
    ]

    result = fetch_pr_metadata._build_comments([], issue_comments)

    assert [c["id"] for c in result["issue_comments"]] == [1, 3]


def test_build_comments_excludes_pr_bot_fsr_notices() -> None:
    """PR Bot FSR reviewer-request notices never block approval.

    Author-only: a human comment quoting the same notice is kept.
    """
    fsr_body = (
        "Bringing in yaowang1999 on behalf of service-retailers because this "
        "change touches a package covered by FSR++ for monolith extraction.\n\n"
        "This is a required, blocking review.\n\n"
        "[//]: # (service-boundary-fsr-hint-service-retailers)"
    )
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/backend/pull/316383#issuecomment-1",
            "body": fsr_body,
            "user": {"login": "faire-pr-bot-backend-app-2[bot]"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/backend/pull/316383#issuecomment-2",
            "body": fsr_body,
            "user": {"login": "carol"},
        },
    ]

    result = fetch_pr_metadata._build_comments([], issue_comments)

    assert [c["id"] for c in result["issue_comments"]] == [2]


def test_build_comments_excludes_pr_bot_machine_user_notices() -> None:
    """Faire/ios#43574: PR Bot's machine user never blocks approval.

    On Faire/ios, PR Bot posts as the `faire-pr-bot` User account (no `[bot]`
    suffix, REST `user.type == "User"`), so neither the App-login match nor the
    process-bot annotation caught its proto enum notice. Author-only: a human
    comment quoting the same notice is kept.
    """
    notice_body = (
        "Hey colinhumber! Looks like you're using the proto enum `unknown`, "
        "please make sure this usage is intended (sometimes we want `nil` "
        "instead).\n\n\n"
        "[//]: # (ios_proto_enum_unknown_detection)"
    )
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/ios/pull/43574#issuecomment-1",
            "body": notice_body,
            "user": {"login": "faire-pr-bot", "type": "User"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/ios/pull/43574#issuecomment-2",
            "body": notice_body,
            "user": {"login": "carol", "type": "User"},
        },
    ]

    result = fetch_pr_metadata._build_comments(
        [], issue_comments, pr_author="colinhumber"
    )

    assert [c["id"] for c in result["issue_comments"]] == [2]
    assert [c["id"] for c in result["unresolved_gate"]["issue_comments"]] == [2]


def test_build_comments_flags_pr_author_review_comments_non_blocking() -> None:
    """CREV-377: author comments stay visible but can never block approval.

    Replaces the LLM-judged CREV-267 exception. They are annotated rather than
    deleted so the author's "done" still closes the reviewer's concern, and
    dropped from `dedup_pool` so neither can suppress a current-run finding.
    """
    threads = [
        {
            "isResolved": False,
            "subjectType": "LINE",
            "comments": {
                "nodes": [
                    {
                        "databaseId": 1,
                        "url": "https://github.com/Faire/backend/pull/1#discussion_r1",
                        "path": "src/a.kt",
                        "line": 5,
                        "originalLine": 5,
                        "body": "probably need to extract this to a core module later",
                        "outdated": False,
                        "author": {"login": "quinnbudan"},
                        "replyTo": None,
                        "reactionGroups": [],
                    }
                ]
            },
        },
        {
            "isResolved": False,
            "subjectType": "LINE",
            "comments": {
                "nodes": [
                    {
                        "databaseId": 2,
                        "url": "https://github.com/Faire/backend/pull/1#discussion_r2",
                        "path": "src/b.kt",
                        "line": 8,
                        "originalLine": 8,
                        "body": "This will NPE when the list is empty.",
                        "outdated": False,
                        "author": {"login": "carol"},
                        "replyTo": None,
                        "reactionGroups": [],
                    },
                    {
                        "databaseId": 3,
                        "url": "https://github.com/Faire/backend/pull/1#discussion_r3",
                        "path": "src/b.kt",
                        "line": 8,
                        "originalLine": 8,
                        "body": "done",
                        "outdated": False,
                        "author": {"login": "quinnbudan"},
                        "replyTo": {"databaseId": 2},
                        "reactionGroups": [],
                    },
                ]
            },
        },
    ]

    result = fetch_pr_metadata._build_comments(threads, [], pr_author="quinnbudan")

    # Everything stays in the raw array...
    assert [c["id"] for c in result["review_comments"]] == [1, 2, 3]
    # ...and in the gate slice, but the author's own comments cannot block.
    gate = {
        c["id"]: c["blocking_eligible"]
        for c in result["unresolved_gate"]["review_comments"]
    }
    assert gate == {1: False, 2: True, 3: False}
    # Dedup must not compare against author comments at all: one suppressing a
    # finding would leave nothing to block on (CREV-377).
    assert [c["id"] for c in result["dedup_pool"]["review_comments"]] == [2]


def test_build_comments_flags_pr_author_issue_comments_non_blocking() -> None:
    """CREV-377: author narration stays readable but cannot withhold approval."""
    issue_comments = [
        {
            "id": 1,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-1",
            "body": "Explaining the approach: the retry lives in the caller for now.",
            "user": {"login": "quinnbudan"},
        },
        {
            "id": 2,
            "html_url": "https://github.com/Faire/shared-eng/pull/519#issuecomment-2",
            "body": "Please add a null check in FooService.",
            "user": {"login": "carol"},
        },
    ]

    result = fetch_pr_metadata._build_comments(
        [], issue_comments, pr_author="quinnbudan"
    )

    assert [c["id"] for c in result["issue_comments"]] == [1, 2]
    gate = {
        c["id"]: c["blocking_eligible"]
        for c in result["unresolved_gate"]["issue_comments"]
    }
    assert gate == {1: False, 2: True}
    assert [c["id"] for c in result["dedup_pool"]["issue_comments"]] == [2]


def test_hunk_ranges_reads_both_ranges_and_ignores_plus_lines_in_bodies():
    """Omitted counts mean 1, and an added line whose text starts with `++ ` is
    body, not a new `+++` file header."""
    diff = (
        "diff --git a/a.txt b/a.txt\n"
        "--- a/a.txt\n"
        "+++ b/a.txt\n"
        "@@ -3 +3 @@\n"
        "-old\n"
        "+new\n"
        "@@ -10,2 +9,0 @@\n"
        "-gone\n"
        "-gone\n"
        "@@ -20,0 +18,2 @@\n"
        "+++ not a header\n"
        "+added\n"
        "diff --git a/old.txt b/old.txt\n"
        "--- a/old.txt\n"
        "+++ /dev/null\n"
        "@@ -1 +0,0 @@\n"
        "-x\n"
    )

    assert fetch_pr_metadata._hunk_ranges(diff) == {
        "a.txt": [(3, 1, 1), (9, 0, 2), (18, 2, 0)]
    }


@pytest.mark.parametrize(
    ("line", "origin"),
    [
        (2, 2),  # before every hunk
        (3, None),  # changed
        (5, 5),  # after a same-size change
        (9, 9),  # the line the deletion follows
        (10, 12),  # after two deleted lines
        (17, 19),
        (18, None),  # inserted
        (19, None),  # inserted
        (20, 20),  # after two inserted lines
    ],
)
def test_origin_line_maps_unchanged_lines_across_hunks(line, origin):
    hunks = [(3, 1, 1), (9, 0, 2), (18, 2, 0)]

    assert fetch_pr_metadata._origin_line(hunks, line) == origin


def test_stack_dedup_on_stages_ancestor_findings(
    fake_subprocess_run, monkeypatch, tmp_path, capsys
):
    """`--stack-dedup on` writes the ancestors' findings to `stack_dedup_pool`."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    pool = {
        "source_prs": [{"number": 518, "url": "u", "state": "open"}],
        "review_comments": [{"id": 1, "body": "finding", "source_pr": 518}],
    }
    seen: dict = {}

    def fake_pool(repo, pr_number, own_commits):
        seen.update(repo=repo, pr_number=pr_number, own_commits=own_commits)
        return pool

    monkeypatch.setattr(
        fetch_pr_metadata.stack_comments, "fetch_stack_dedup_pool", fake_pool
    )

    code, *_, comments_out = _run_main(tmp_path, ["--stack-dedup", "on"])

    assert code == 0
    assert seen == {"repo": "shared-eng", "pr_number": 519, "own_commits": ["c1", "c2"]}
    comments = json.loads(comments_out.read_text())
    assert comments["stack_dedup_pool"] == pool
    # Never in the approval gate: a comment on another PR can't be resolved here.
    assert comments["unresolved_gate"]["review_comments"] == []
    stdout = json.loads(capsys.readouterr().out)
    assert stdout["stack_source_prs"] == 1
    assert stdout["stack_dedup_comments"] == 1


def test_stack_dedup_skipped_when_already_reviewed(
    fake_subprocess_run, monkeypatch, tmp_path
):
    """Dedup does not run on a same-head re-run, so no stack lookup is spent."""
    responses, _ = fake_subprocess_run
    _seed_happy_responses(responses)
    responses[_REVIEWS_ARGV] = (
        0,
        _bot_review(commit_id="bbb222", body=approve_pr.APPROVAL_BODY) + "\n",
        "",
    )
    responses[("git", "merge-base", "--is-ancestor", "bbb222", "bbb222")] = (0, "", "")
    responses[("git", "diff", "bbb222..bbb222")] = (0, "", "")

    def fail_pool(*_a, **_k):
        raise AssertionError("stack lookup must be skipped")

    monkeypatch.setattr(
        fetch_pr_metadata.stack_comments, "fetch_stack_dedup_pool", fail_pool
    )

    code, *_, comments_out = _run_main(tmp_path, ["--stack-dedup", "on"])

    assert code == 0
    assert json.loads(comments_out.read_text())["stack_dedup_pool"] == {
        "source_prs": [],
        "review_comments": [],
    }
