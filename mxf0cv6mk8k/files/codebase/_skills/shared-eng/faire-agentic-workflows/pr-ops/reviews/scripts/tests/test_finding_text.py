"""Tests for finding_text.py."""

from __future__ import annotations

from finding_text import compose_description, has_structured_text


def test_compose_renders_all_three_fields() -> None:
    finding = {
        "problem_summary": "Does `save()` drop the retry?",
        "problem_details": "The early return skips `retry()`.",
        "action": "Move the return below `retry()`.",
    }

    assert compose_description(finding) == (
        "**Problem:** Does `save()` drop the retry?\n\n"
        "**Description:** The early return skips `retry()`.\n\n"
        "**Suggested action:** Move the return below `retry()`."
    )


def test_compose_omits_description_when_details_are_empty() -> None:
    finding = {
        "problem_summary": "The retry is dropped.",
        "problem_details": "   ",
        "action": "Move the return.",
    }

    assert compose_description(finding) == (
        "**Problem:** The retry is dropped.\n\n**Suggested action:** Move the return."
    )


def test_compose_puts_suggestion_block_below_its_label() -> None:
    finding = {
        "problem_summary": "The retry is dropped.",
        "action": "```suggestion\nretry()\nreturn\n```",
    }

    assert compose_description(finding) == (
        "**Problem:** The retry is dropped.\n\n"
        "**Suggested action:**\n\n```suggestion\nretry()\nreturn\n```"
    )


def test_compose_prefers_structured_fields_over_description() -> None:
    finding = {
        "description": "Old text.",
        "problem_summary": "New text.",
        "action": "Fix it.",
    }

    assert compose_description(finding) == (
        "**Problem:** New text.\n\n**Suggested action:** Fix it."
    )


def test_compose_falls_back_to_legacy_description() -> None:
    finding = {"description": "Lead.\n\nDetail.", "problem_summary": ""}

    assert not has_structured_text(finding)
    assert compose_description(finding) == "Lead.\n\nDetail."


def test_compose_returns_empty_string_when_no_text() -> None:
    assert compose_description({"description": 3}) == ""
