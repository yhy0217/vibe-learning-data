"""Tests for pr_bot_comments.py."""

from __future__ import annotations

import pr_bot_comments as pbc


def test_pr_bot_app_logins_are_recognized() -> None:
    assert pbc.is_pr_bot_comment_author("faire-pr-bot-backend-app-2[bot]") is True
    assert pbc.is_pr_bot_comment_author("faire-pr-bot-frontend-app[bot]") is True
    assert pbc.is_pr_bot_comment_author("Faire-PR-Bot-App[bot]") is True


def test_pr_bot_machine_user_login_is_recognized() -> None:
    """Faire/ios#43574: PR Bot posts there as the `faire-pr-bot` User account."""
    assert pbc.is_pr_bot_comment_author("faire-pr-bot") is True
    assert pbc.is_pr_bot_comment_author("Faire-PR-Bot") is True


def test_non_pr_bot_authors_are_kept() -> None:
    assert pbc.is_pr_bot_comment_author("faire-pr-bot-impostor") is False
    assert pbc.is_pr_bot_comment_author("faire-pr-bot-impostor-bot") is False
    assert pbc.is_pr_bot_comment_author("faire-pr-bot2") is False
    assert pbc.is_pr_bot_comment_author("xfaire-pr-bot") is False
    assert pbc.is_pr_bot_comment_author("github-actions[bot]") is False
    assert pbc.is_pr_bot_comment_author("faire-review[bot]") is False
    assert pbc.is_pr_bot_comment_author("carol") is False
    assert pbc.is_pr_bot_comment_author(None) is False
