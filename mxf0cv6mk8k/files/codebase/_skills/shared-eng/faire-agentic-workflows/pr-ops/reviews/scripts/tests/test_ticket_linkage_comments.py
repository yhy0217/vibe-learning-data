"""Tests for ticket_linkage_comments.py."""

from __future__ import annotations

import ticket_linkage_comments as tlc


def test_is_linear_bot_accepts_linear_variants() -> None:
    assert tlc.is_linear_bot("linear[bot]") is True
    assert tlc.is_linear_bot("linear") is True
    assert tlc.is_linear_bot("Linear-App[bot]") is True
    assert tlc.is_linear_bot("linear-code[bot]") is True
    assert tlc.is_linear_bot("linear-sync[bot]") is True


def test_is_linear_bot_rejects_reviewers_humans_and_other_trackers() -> None:
    assert tlc.is_linear_bot("faire-review[bot]") is False
    assert tlc.is_linear_bot("cursor[bot]") is False
    assert tlc.is_linear_bot("jira[bot]") is False
    assert tlc.is_linear_bot("carol") is False
    assert tlc.is_linear_bot("") is False
    assert tlc.is_linear_bot(None) is False
