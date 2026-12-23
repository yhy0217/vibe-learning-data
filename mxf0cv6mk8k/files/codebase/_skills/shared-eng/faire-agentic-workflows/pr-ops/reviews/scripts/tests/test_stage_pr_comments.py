"""Tests for stage_pr_comments.py (formerly filter_to_review_bots.py)."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import pytest
import stage_pr_comments


def _write_comments(
    path: Path,
    *,
    review_comments: list[dict[str, Any]] | None = None,
    issue_comments: list[dict[str, Any]] | None = None,
) -> None:
    payload = {
        "review_comments": review_comments or [],
        "issue_comments": issue_comments or [],
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def test_stage_comments_keeps_every_author_and_tags_tool() -> None:
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": 12,
                "original_line": 10,
                "body": "Guard against None.",
                "author": "faire-review[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 2,
                "path": "src/b.py",
                "line": 30,
                "original_line": 30,
                "body": "Lint: missing return.",
                "author": "cursor[bot]",
                "outdated": True,
                "subject_type": "line",
            },
            {
                "id": 3,
                "path": "src/c.py",
                "line": 5,
                "original_line": 5,
                "body": "Codex: extract helper.",
                "author": "chatgpt-codex-connector[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 4,
                "path": "src/d.py",
                "line": 7,
                "original_line": 7,
                "body": "Looks good!",
                "author": "human-reviewer",
                "outdated": False,
                "subject_type": "line",
            },
        ],
        "issue_comments": [
            {"id": 100, "body": "Approving.", "author": "human-reviewer"},
            {"id": 101, "body": "Tests pass.", "author": "faire-review[bot]"},
        ],
    }

    staged = stage_pr_comments.stage_comments(payload)

    # Human comments are no longer dropped — they get the same llm_verdict
    # label as the AI reviewers, tagged `human` so the local grouping and
    # by_tool summary can still tell them apart.
    tools_by_id = {entry["id"]: entry["tool"] for entry in staged}
    assert tools_by_id == {
        1: "faire-review",
        2: "cursor-bugbot",
        3: "codex",
        4: "human",
        100: "human",
        101: "faire-review",
    }
    by_id = {entry["id"]: entry for entry in staged}
    # Humans keep their real login as the clustering key but post with the
    # anonymized `source` "human"; bots post their canonical login.
    assert by_id[4]["author"] == "human-reviewer"
    assert by_id[4]["source"] == "human"
    assert by_id[100]["author"] == "human-reviewer"
    assert by_id[100]["source"] == "human"
    assert by_id[1]["source"] == "faire-review[bot]"
    assert by_id[4]["is_bot"] is False
    assert by_id[1]["is_bot"] is True
    assert by_id[100]["path"] is None
    assert by_id[100]["subject_type"] is None


def test_stage_comments_tags_unknown_bots_and_drops_invalid_entries() -> None:
    payload = {
        "review_comments": [
            {"id": 1, "body": "x", "author": "github-actions[bot]"},
            {"id": 2, "body": "x", "author": None},
            {"id": 3, "body": "x", "author": ""},
            "not-a-dict",
        ],
        "issue_comments": [
            {"id": 100, "body": "x", "author": "dependabot[bot]"},
        ],
    }

    staged = stage_pr_comments.stage_comments(payload)
    # Only entries with no usable author (or that aren't objects) drop out.
    assert [entry["id"] for entry in staged] == [1, 100]
    assert all(entry["tool"] == "other-bot" for entry in staged)
    assert all(entry["is_bot"] is True for entry in staged)
    # Unknown bots keep their real GitHub login as the verdict `source` —
    # the `other-bot` tag is local grouping only.
    assert [entry["source"] for entry in staged] == [
        "github-actions[bot]",
        "dependabot[bot]",
    ]
    assert [entry["author"] for entry in staged] == [
        "github-actions[bot]",
        "dependabot[bot]",
    ]


def test_stage_comments_prefers_fetcher_author_is_bot_flag() -> None:
    # GraphQL returns GitHub App logins as bare slugs (`dependabot`), so the
    # login shape alone would call them human. The fetcher's `author_is_bot`
    # (GraphQL __typename == "Bot") is authoritative, and the login is
    # canonicalized to `<slug>[bot]` so inline + issue comments from one
    # app share a single source.
    payload = {
        "review_comments": [
            {"id": 1, "body": "x", "author": "dependabot", "author_is_bot": True},
            {"id": 2, "body": "x", "author": "github-actions", "author_is_bot": True},
            # A person whose login happens to end in `-bot` is NOT a bot
            # when the fetcher says so.
            {"id": 3, "body": "x", "author": "robo-bot", "author_is_bot": False},
            # Known reviewer slug is a bot even if the flag is missing/false.
            {"id": 4, "body": "x", "author": "faire-review", "author_is_bot": False},
        ],
        "issue_comments": [
            {
                "id": 100,
                "body": "x",
                "author": "dependabot[bot]",
                "author_is_bot": True,
            },
        ],
    }
    by_id = {e["id"]: e for e in stage_pr_comments.stage_comments(payload)}
    assert by_id[1]["tool"] == "other-bot"
    assert by_id[1]["author"] == "dependabot[bot]"
    assert by_id[1]["source"] == "dependabot[bot]"
    assert by_id[2]["author"] == "github-actions[bot]"
    assert by_id[3]["tool"] == "human"
    assert by_id[3]["author"] == "robo-bot"
    assert by_id[3]["source"] == "human"
    assert by_id[4]["tool"] == "faire-review"
    assert by_id[4]["author"] == "faire-review[bot]"
    # Inline (bare slug) and issue (`[bot]`) comments collapse to one source.
    assert by_id[100]["source"] == by_id[1]["source"]


def test_stage_comments_falls_back_to_login_shape_without_flag() -> None:
    payload = {
        "issue_comments": [
            {"id": 1, "body": "x", "author": "renovate[bot]"},
            {"id": 2, "body": "x", "author": "some-ci-bot"},
            {"id": 3, "body": "x", "author": "a-person"},
        ],
    }
    by_id = {e["id"]: e for e in stage_pr_comments.stage_comments(payload)}
    assert by_id[1]["tool"] == "other-bot"
    assert by_id[1]["author"] == "renovate[bot]"
    assert by_id[2]["tool"] == "other-bot"
    assert by_id[2]["author"] == "some-ci-bot[bot]"
    assert by_id[3]["tool"] == "human"
    assert by_id[3]["source"] == "human"


def test_stage_comments_handles_file_level_review_comment_without_line() -> None:
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": None,
                "original_line": None,
                "body": "File-level comment from cursor.",
                "author": "cursor[bot]",
                "outdated": False,
                "subject_type": "file",
            },
        ],
        "issue_comments": [],
    }

    [entry] = stage_pr_comments.stage_comments(payload)
    assert entry["line"] is None
    assert entry["subject_type"] == "file"
    assert entry["tool"] == "cursor-bugbot"


def test_stage_comments_falls_back_to_original_line_when_line_is_none() -> None:
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": None,
                "original_line": 42,
                "body": "Anchor moved but original is set.",
                "author": "faire-review[bot]",
                "outdated": True,
                "subject_type": "line",
            },
        ],
        "issue_comments": [],
    }

    [entry] = stage_pr_comments.stage_comments(payload)
    assert entry["line"] == 42
    assert entry["outdated"] is True


def test_stage_comments_extracts_original_finding_id_for_faire_review() -> None:
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": 12,
                "original_line": 12,
                "body": (
                    "Guard against None.\n\n"
                    "<!-- faire-finding-id: 11111111-1111-4111-8111-111111111111 -->\n"
                ),
                "author": "faire-review[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            # cursor comment with the same embed must NOT carry the id —
            # only faire-review[bot] writes the finding-id embed, and
            # cursor finding-ids are not part of our schema.
            {
                "id": 2,
                "path": "src/b.py",
                "line": 12,
                "original_line": 12,
                "body": (
                    "Different bot.\n\n"
                    "<!-- faire-finding-id: 22222222-2222-4222-8222-222222222222 -->"
                ),
                "author": "cursor[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            # A human quoting a faire-review comment (embed included) must
            # not inherit its finding id either.
            {
                "id": 3,
                "path": "src/c.py",
                "line": 12,
                "original_line": 12,
                "body": (
                    "Quoting the bot.\n\n"
                    "<!-- faire-finding-id: 33333333-3333-4333-8333-333333333333 -->"
                ),
                "author": "human-reviewer",
                "outdated": False,
                "subject_type": "line",
            },
        ],
        "issue_comments": [],
    }

    by_id = {
        entry["id"]: entry["original_finding_id"]
        for entry in stage_pr_comments.stage_comments(payload)
    }
    assert by_id == {
        1: "11111111-1111-4111-8111-111111111111",
        2: None,
        3: None,
    }


def test_stage_comments_extracts_live_markdown_finding_id_trailer() -> None:
    live_uuid = "997293fe-ede8-458e-824c-0d241cf7ef00"
    quoted_uuid = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    signed_uuid = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": 12,
                "original_line": 12,
                "body": (
                    "Guard against None.\n\n"
                    "---\n"
                    "*Generated by Faire Review*\n\n"
                    f"[//]: # (faire-review-finding-id: {live_uuid})\n"
                    "[//]: # (faire-review-skill-id: review-logic-correctness)\n"
                    "[//]: # (faire-review-bot)\n"
                ),
                "author": "faire-review[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 2,
                "path": "src/b.py",
                "line": 15,
                "original_line": 15,
                "body": (
                    f"Old docs mention <!-- faire-finding-id: {quoted_uuid} -->.\n\n"
                    f"[//]: # (faire-review-finding-id: {signed_uuid})\n"
                    "[//]: # (faire-review-bot)\n\n"
                    "[//]: # (faire-review-sig:v1:" + "0" * 64 + ")\n"
                ),
                "author": "faire-review",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 3,
                "path": "src/c.py",
                "line": 20,
                "original_line": 20,
                "body": f"Other bot.\n\n[//]: # (faire-review-finding-id: {live_uuid})\n",
                "author": "cursor[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 4,
                "path": "src/d.py",
                "line": 25,
                "original_line": 25,
                "body": f"Quoting.\n\n[//]: # (faire-review-finding-id: {live_uuid})\n",
                "author": "human-reviewer",
                "outdated": False,
                "subject_type": "line",
            },
        ],
        "issue_comments": [],
    }

    by_id = {
        entry["id"]: entry["original_finding_id"]
        for entry in stage_pr_comments.stage_comments(payload)
    }
    assert by_id == {
        1: live_uuid,
        2: signed_uuid,
        3: None,
        4: None,
    }


def test_stage_comments_canonicalizes_author_to_bot_suffix() -> None:
    # GitHub returns bot logins in two forms: GraphQL reviewThreads gives the
    # bare slug (`faire-review`), REST issue comments give the suffixed form
    # (`faire-review[bot]`). Both must normalize to the canonical `[bot]` form
    # so the downstream `source` column is consistent for the dashboard.
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": 10,
                "original_line": 10,
                "body": "Bare GraphQL author login.",
                "author": "faire-review",  # bare, from GraphQL
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 2,
                "path": "src/b.py",
                "line": 20,
                "original_line": 20,
                "body": "Already-suffixed author login.",
                "author": "cursor[bot]",  # suffixed, unchanged
                "outdated": False,
                "subject_type": "line",
            },
        ],
        "issue_comments": [
            {
                "id": 100,
                "body": "Bare issue-comment author.",
                "author": "chatgpt-codex-connector",
            },
            # Humans keep their login as `author`; `source` is "human".
            {"id": 101, "body": "Human.", "author": "Jane-Doe"},
            {"id": 102, "body": "Other bot.", "author": "renovate[bot]"},
        ],
    }

    by_id = {
        entry["id"]: entry["author"]
        for entry in stage_pr_comments.stage_comments(payload)
    }
    assert by_id == {
        1: "faire-review[bot]",
        2: "cursor[bot]",
        100: "chatgpt-codex-connector[bot]",
        101: "Jane-Doe",
        102: "renovate[bot]",
    }


def test_stage_comments_marks_pr_author_and_reply_context() -> None:
    payload = {
        "review_comments": [
            {
                "id": 1,
                "path": "src/a.py",
                "line": 10,
                "original_line": 10,
                "body": "Please guard None here.",
                "author": "reviewer-one",
                "outdated": False,
                "subject_type": "line",
                "in_reply_to_id": None,
            },
            {
                "id": 2,
                "path": "src/a.py",
                "line": 10,
                "original_line": 10,
                "body": "Fixed, thanks!",
                "author": "PR-Author",  # case differs from pr_summary.json
                "outdated": False,
                "subject_type": "line",
                "in_reply_to_id": 1,
            },
        ],
        "issue_comments": [
            {"id": 100, "body": "Summary from the bot.", "author": "faire-review[bot]"},
        ],
    }

    by_id = {
        entry["id"]: entry
        for entry in stage_pr_comments.stage_comments(payload, pr_author="pr-author")
    }
    assert by_id[1]["is_pr_author"] is False
    assert by_id[1]["in_reply_to_id"] is None
    assert by_id[2]["is_pr_author"] is True
    assert by_id[2]["in_reply_to_id"] == 1
    assert by_id[2]["tool"] == "human"
    assert by_id[2]["author"] == "PR-Author"
    assert by_id[2]["source"] == "human"
    assert by_id[100]["is_pr_author"] is False
    assert by_id[100]["in_reply_to_id"] is None
    assert all(entry["pr_author"] == "pr-author" for entry in by_id.values())


def test_stage_comments_without_pr_author_marks_nobody() -> None:
    payload = {
        "issue_comments": [{"id": 1, "body": "x", "author": "someone"}],
    }
    [entry] = stage_pr_comments.stage_comments(payload)
    assert entry["is_pr_author"] is False
    assert entry["pr_author"] is None


def test_stage_comments_handles_missing_arrays_gracefully() -> None:
    assert stage_pr_comments.stage_comments({}) == []
    assert (
        stage_pr_comments.stage_comments(
            {"review_comments": None, "issue_comments": None}
        )
        == []
    )


def test_stage_comments_rejects_non_list_arrays() -> None:
    with pytest.raises(ValueError, match="`review_comments`"):
        stage_pr_comments.stage_comments({"review_comments": "oops"})


def test_main_writes_staged_file_and_emits_summary(tmp_path: Path) -> None:
    comments_in = tmp_path / "pr_comments.json"
    comments_out = tmp_path / "staged_comments.json"
    _write_comments(
        comments_in,
        review_comments=[
            {
                "id": 1,
                "path": "src/a.py",
                "line": 12,
                "original_line": 12,
                "body": "From faire-review.",
                "author": "faire-review[bot]",
                "outdated": False,
                "subject_type": "line",
            },
            {
                "id": 2,
                "path": "src/b.py",
                "line": 30,
                "original_line": 30,
                "body": "From cursor.",
                "author": "cursor[bot]",
                "outdated": True,
                "subject_type": "line",
            },
        ],
        issue_comments=[
            {
                "id": 100,
                "body": "General codex comment.",
                "author": "chatgpt-codex-connector[bot]",
            },
            {"id": 101, "body": "Will fix.", "author": "the-author"},
            {"id": 102, "body": "Build passed.", "author": "buildkite[bot]"},
        ],
    )
    pr_summary = tmp_path / "pr_summary.json"
    pr_summary.write_text(json.dumps({"author": "the-author"}), encoding="utf-8")

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = stage_pr_comments.main(
            [
                "--comments-in",
                str(comments_in),
                "--comments-out",
                str(comments_out),
                "--pr-summary",
                str(pr_summary),
            ]
        )

    assert code == 0
    summary = json.loads(stdout.getvalue())
    assert summary["comment_count"] == 5
    assert summary["by_tool"] == {
        "faire-review": 1,
        "cursor-bugbot": 1,
        "codex": 1,
        "human": 1,
        "other-bot": 1,
    }

    written = json.loads(comments_out.read_text(encoding="utf-8"))
    by_id = {entry["id"]: entry for entry in written["comments"]}
    assert by_id[101]["is_pr_author"] is True
    assert by_id[101]["source"] == "human"
    assert by_id[102]["author"] == "buildkite[bot]"


def test_main_tolerates_missing_pr_summary(tmp_path: Path) -> None:
    comments_in = tmp_path / "pr_comments.json"
    comments_out = tmp_path / "staged_comments.json"
    _write_comments(
        comments_in,
        issue_comments=[{"id": 1, "body": "x", "author": "someone"}],
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = stage_pr_comments.main(
            [
                "--comments-in",
                str(comments_in),
                "--comments-out",
                str(comments_out),
                "--pr-summary",
                str(tmp_path / "missing_summary.json"),
            ]
        )

    assert code == 0
    written = json.loads(comments_out.read_text(encoding="utf-8"))
    assert written["comments"][0]["is_pr_author"] is False


def test_main_returns_error_on_missing_input_file(
    tmp_path: Path, caplog: pytest.LogCaptureFixture
) -> None:
    with caplog.at_level("ERROR"):
        code = stage_pr_comments.main(
            [
                "--comments-in",
                str(tmp_path / "missing.json"),
                "--comments-out",
                str(tmp_path / "out.json"),
            ]
        )
    assert code == 1
    assert any("Failed to read comments file" in r.message for r in caplog.records)
