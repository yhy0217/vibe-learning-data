"""Tests for write_empty_unresolved_comments.py."""

from __future__ import annotations

import json
from pathlib import Path

import approve_pr
import fetch_pr_metadata
import write_empty_unresolved_comments as weuc

_AUTHOR_NOTE = {
    "id": 1,
    "html_url": "https://github.com/Faire/ai-executor/pull/1377#issuecomment-1",
    "body": "Two checks are red because they are approval gates.",
    "user": {"login": "geojakes", "type": "User"},
}
_REVIEWER_CONCERN = {
    "id": 2,
    "html_url": "https://github.com/Faire/ai-executor/pull/1377#issuecomment-2",
    "body": "Please add a null check.",
    "user": {"login": "carol", "type": "User"},
}


def _write_pr_comments(tmp_path: Path, issue_comments: list[dict]) -> Path:
    path = tmp_path / "pr_comments.json"
    payload = fetch_pr_metadata._build_comments(
        [], issue_comments, pr_author="geojakes"
    )
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


def test_writes_empty_comments_that_approve_pr_reads(tmp_path: Path, capsys) -> None:
    pr_comments = _write_pr_comments(tmp_path, [_AUTHOR_NOTE])
    unresolved_out = tmp_path / "comments" / "unresolved_comments.json"

    code = weuc.main(
        [
            "--pr-comments",
            str(pr_comments),
            "--unresolved-out",
            str(unresolved_out),
        ]
    )

    assert code == 0
    assert json.loads(capsys.readouterr().out) == {
        "evaluated_count": 0,
        "unresolved_count": 0,
    }
    assert approve_pr._read_unresolved_comments(unresolved_out) == []


def test_refuses_when_a_comment_is_blocking_eligible(tmp_path: Path) -> None:
    pr_comments = _write_pr_comments(tmp_path, [_AUTHOR_NOTE, _REVIEWER_CONCERN])
    unresolved_out = tmp_path / "comments" / "unresolved_comments.json"

    code = weuc.main(
        [
            "--pr-comments",
            str(pr_comments),
            "--unresolved-out",
            str(unresolved_out),
        ]
    )

    assert code == 1
    assert not unresolved_out.exists()
