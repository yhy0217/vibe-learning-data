"""Tests for advisory_review_comments.py (CREV-377)."""

from __future__ import annotations

import advisory_review_comments as arc

_SKILL_REVIEW_BODY = """<!-- skill-reviewer -->
## Skill Review
_Automated feedback — not required to merge._

**1.** `SKILL.md:12` — description could be tighter
→ Consider naming the trigger explicitly.
"""


def test_marker_detected_for_each_workflow() -> None:
    assert arc.has_advisory_review_marker(_SKILL_REVIEW_BODY) is True
    assert arc.has_advisory_review_marker("<!-- agent-reviewer -->\n## Agent Review")
    assert arc.has_advisory_review_marker(
        "<!-- agent-package-reviewer -->\n## Agent Package Review"
    )


def test_marker_rejects_unrelated_bodies() -> None:
    assert arc.has_advisory_review_marker("Please fix the null check.") is False
    assert arc.has_advisory_review_marker("") is False
    assert arc.has_advisory_review_marker(None) is False


def test_bot_authored_advisory_comment_is_filtered() -> None:
    assert (
        arc.is_advisory_review_bot_comment("github-actions[bot]", _SKILL_REVIEW_BODY)
        is True
    )


def test_human_comment_with_marker_is_kept() -> None:
    """Body text alone never drops a human comment (mirrors CREV-329)."""
    assert arc.is_advisory_review_bot_comment("carol", _SKILL_REVIEW_BODY) is False


def test_bot_comment_without_marker_is_kept() -> None:
    assert (
        arc.is_advisory_review_bot_comment(
            "github-actions[bot]", "CI failed: fix the unit tests before merge."
        )
        is False
    )
