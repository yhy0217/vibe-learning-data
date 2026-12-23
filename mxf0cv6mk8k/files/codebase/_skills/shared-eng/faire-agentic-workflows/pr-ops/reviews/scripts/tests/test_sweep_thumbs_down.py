"""Tests for sweep_thumbs_down.py."""

from __future__ import annotations

import json
from datetime import datetime, timezone
from pathlib import Path

import post_github_comments
import pytest
import sweep_thumbs_down as sweep

NOW = datetime(2026, 10, 22, 5, 7, tzinfo=timezone.utc)
DESCRIPTION = "`foo` is read before it is assigned."
BODY = post_github_comments._format_comment_body(
    {
        "id": "f-1",
        "skill_id": "kotlin-testing",
        "description": DESCRIPTION,
        "severity": 0.5,
    }
)


def _row(
    comment_id: int,
    skill_id: str | None = "kotlin-testing",
    minus_count: int = 1,
    repo: str = "Faire/backend",
    pr_number: int = 100,
) -> dict:
    return {
        "comment_id": comment_id,
        "repo": repo,
        "pr_number": pr_number,
        "created_at": f"2026-10-21T00:00:{comment_id % 60:02d}",
        "plus_count": 1,
        "minus_count": minus_count,
        "skill_id": skill_id,
        "finding_id": f"f-{comment_id}",
        "body": BODY if minus_count >= sweep.HUMAN_MINUS_MIN else None,
    }


def _rows(
    skill_id: str | None, posted: int, thumbs_down: int, start: int = 1, **kw
) -> list[dict]:
    return [
        _row(start + i, skill_id, minus_count=2 if i < thumbs_down else 1, **kw)
        for i in range(posted)
    ]


def _skill(plan: dict, skill_id: str) -> dict:
    return next(s for s in plan["skills"] if s["skill_id"] == skill_id)


def test_day_window_ends_at_eastern_midnight() -> None:
    assert sweep.day_window(1, now=NOW) == {
        "start": "2026-10-21T04:00:00",
        "end": "2026-10-22T04:00:00",
        "days": 1,
        "workdays": 1,
        "timezone": "America/New_York",
    }


def test_day_window_on_monday_reaches_back_to_friday() -> None:
    monday = datetime(2026, 10, 26, 20, 30, tzinfo=timezone.utc)
    window = sweep.day_window(1, now=monday)
    assert (window["start"], window["days"], window["workdays"]) == (
        "2026-10-23T04:00:00",
        3,
        1,
    )


def test_resumed_weekend_window_keeps_the_one_day_bar(tmp_path: Path) -> None:
    monday = datetime(2026, 10, 26, 20, 30, tzinfo=timezone.utc)
    window = sweep.day_window(1, resume_from="2026-10-23T04:00:00", now=monday)
    assert (window["days"], window["workdays"]) == (3, 1)
    rows_path = tmp_path / "rows.json"
    rows_path.write_text(
        json.dumps({"window": window, "rows": _rows("kotlin-testing", 30, 3)})
    )
    plan_path = tmp_path / "plan.json"
    sweep.main(
        [
            "--rows-json",
            str(rows_path),
            "--plan-out",
            str(plan_path),
        ]
    )
    plan = json.loads(plan_path.read_text())
    assert plan["thresholds"]["min_thumbs_down"] == 2
    assert plan["skills"][0]["triggered"] is True


def test_day_window_resumes_from_the_previous_end() -> None:
    window = sweep.day_window(1, resume_from="2026-10-20T04:00:00", now=NOW)
    assert (window["start"], window["end"], window["days"], window["workdays"]) == (
        "2026-10-20T04:00:00",
        "2026-10-22T04:00:00",
        2,
        2,
    )


def test_day_window_is_empty_once_today_is_covered() -> None:
    for already in ("2026-10-22T04:00:00", "2026-10-25T04:00:00"):
        window = sweep.day_window(1, resume_from=already, now=NOW)
        assert window["days"] == 0
        assert window["start"] == window["end"] == "2026-10-22T04:00:00"


def test_day_window_caps_the_resumed_span() -> None:
    window = sweep.day_window(
        1, resume_from="2026-09-01T04:00:00", max_days=14, now=NOW
    )
    assert (window["start"], window["days"]) == ("2026-10-08T04:00:00", 14)


def test_previous_window_end_reads_plan_or_returns_none(tmp_path: Path) -> None:
    assert sweep.previous_window_end(None) is None
    assert sweep.previous_window_end(tmp_path / "missing.json") is None
    plan_path = tmp_path / "plan.json"
    plan_path.write_text(json.dumps({"window": {"end": "2026-10-21T04:00:00"}}))
    assert sweep.previous_window_end(plan_path) == "2026-10-21T04:00:00"


@pytest.mark.parametrize(
    "payload",
    [
        '{"window_days": 7, "skills": []}',
        '{"window": {"start": "2026-10-21T04:00:00"}}',
        '{"window": {"end": "yesterday"}}',
        '{"window": null}',
        "not json",
    ],
)
def test_previous_window_end_ignores_unusable_plans(
    tmp_path: Path, payload: str
) -> None:
    plan_path = tmp_path / "plan.json"
    plan_path.write_text(payload)
    assert sweep.previous_window_end(plan_path) is None


def test_day_window_spans_the_dst_change() -> None:
    monday_after_dst_end = datetime(2026, 11, 2, 5, 7, tzinfo=timezone.utc)
    window = sweep.day_window(3, now=monday_after_dst_end)
    assert window["start"] == "2026-10-30T04:00:00"
    assert window["end"] == "2026-11-02T05:00:00"


def test_strip_review_markup_keeps_only_the_finding() -> None:
    assert "[//]: # (faire-review-bot)" in BODY
    assert sweep.strip_review_markup(BODY) == DESCRIPTION


def test_strip_review_markup_unwraps_multi_paragraph_alert_and_keeps_occurrences() -> (
    None
):
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "description": "Lead.\n\n> quoted\n\nDetail.",
            "severity": 1.0,
            "occurrences": ["[`a.kt:3`](https://example/a.kt#L3)"],
        }
    )

    assert sweep.strip_review_markup(body) == (
        "**Lead.**\n\n> quoted\n\nDetail.\n\n"
        "**This also applies at 1 other site:**\n\n"
        "- [`a.kt:3`](https://example/a.kt#L3)\n\n"
        "Fixing every site in one pass stops this coming back on the next commit."
    )


def test_strip_review_markup_unwraps_the_badge_row_and_alert() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "description": DESCRIPTION,
            "severity": 0.5,
            "finding_type": "edge_case",
        }
    )
    assert body.count("<picture>") == 2
    assert "<kbd>" not in body
    assert sweep.strip_review_markup(body) == DESCRIPTION


def test_strip_review_markup_reads_a_structured_comment_as_plain_text() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "severity": 0.5,
            "finding_type": "edge_case",
            "problem_summary": "`foo` is read before it is assigned.",
            "problem_details": "The read is on line 3.",
            "action": "Assign `foo` first:\n\n```kotlin\n> kept\n```",
            "occurrences": ["[`a.kt:3`](https://example/a.kt#L3)"],
        }
    )

    assert sweep.strip_review_markup(body) == (
        "**Problem:** `foo` is read before it is assigned.\n\n"
        "**Description:** The read is on line 3.\n\n"
        "**Suggested action:** Assign `foo` first:\n\n```kotlin\n> kept\n```\n\n"
        "**This also applies at 1 other site:**\n\n"
        "- [`a.kt:3`](https://example/a.kt#L3)\n\n"
        "Fixing every site in one pass stops this coming back on the next commit."
    )


@pytest.mark.parametrize("product_area", [None, "AI_TOOLS"])
def test_strip_review_markup_drops_the_current_footer(product_area: str | None) -> None:
    finding = {
        "id": "f-1",
        "skill_id": "kotlin-testing",
        "description": DESCRIPTION,
        "severity": 0.5,
    }
    if product_area:
        finding["product_area"] = product_area
    body = post_github_comments._format_comment_body(finding)

    assert post_github_comments.FEEDBACK_CHANNEL_LINK in body
    assert sweep.strip_review_markup(body) == DESCRIPTION


@pytest.mark.parametrize(
    "footer",
    [
        "*Faire Review (AI) [`kotlin-testing`] — owned by the `AI_TOOLS` pod*"
        f" · {post_github_comments.FEEDBACK_CHANNEL_LINK}",
        "*Faire Review (AI) [`kotlin-testing`]*"
        f" · {post_github_comments.FEEDBACK_CHANNEL_LINK}",
        f"*Faire Review (AI)* · {post_github_comments.FEEDBACK_CHANNEL_LINK}",
        "*Owned by the `AI_TOOLS` pod*"
        f" · {post_github_comments.FEEDBACK_CHANNEL_LINK}",
        post_github_comments.FEEDBACK_CHANNEL_LINK,
    ],
)
def test_strip_review_markup_drops_every_posted_footer(footer: str) -> None:
    body = (
        "<kbd>P2</kbd> <kbd>kotlin-testing</kbd>\n\n"
        f"> [!WARNING]\n> {DESCRIPTION}\n"
        f"\n---\n{footer}\n"
        "\n[//]: # (faire-review-finding-id: f-1)\n"
        "[//]: # (faire-review-skill-id: kotlin-testing)\n"
        "[//]: # (faire-review-bot)\n"
    )

    assert sweep.strip_review_markup(body) == DESCRIPTION


@pytest.mark.parametrize(
    "footer",
    [
        "<sub>*Owned by the `AI_TOOLS` pod*"
        f" · {post_github_comments.FEEDBACK_CHANNEL_LINK}</sub>",
        f"<sub>{post_github_comments.FEEDBACK_CHANNEL_LINK}</sub>",
    ],
)
def test_strip_review_markup_drops_a_small_footer_with_no_rule(footer: str) -> None:
    body = (
        "<kbd>P2</kbd> <kbd>kotlin-testing</kbd>\n\n"
        f"> [!WARNING]\n> {DESCRIPTION}\n"
        f"\n{footer}\n"
        "\n[//]: # (faire-review-finding-id: f-1)\n"
        "[//]: # (faire-review-skill-id: kotlin-testing)\n"
        "[//]: # (faire-review-bot)\n"
    )

    assert sweep.strip_review_markup(body) == DESCRIPTION


def test_strip_review_markup_reads_a_comment_with_labeled_fields() -> None:
    body = (
        "<kbd>P2</kbd> <kbd>kotlin-testing</kbd>\n\n"
        "> [!WARNING]\n"
        "> **Problem:** `foo` is read before it is assigned.\n"
        ">\n"
        "> **Suggested action:** Assign `foo` first.\n"
        "\n---\n"
        "*Faire Review (AI) [`kotlin-testing`]*\n"
    )

    assert sweep.strip_review_markup(body) == (
        "**Problem:** `foo` is read before it is assigned.\n\n"
        "**Suggested action:** Assign `foo` first."
    )


@pytest.mark.parametrize(
    "body",
    [
        "🟠 Legacy finding.\n\n---\n*Faire Review (AI)* · feedback\n",
        "<kbd>Ctrl</kbd> <kbd>C</kbd>\n\nCopies the row.",
        "> [!NOTE]\n> Not opened by a badge line.",
    ],
)
def test_strip_review_markup_leaves_other_layouts_alone(body: str) -> None:
    expected = body.split("\n---\n", 1)[0].strip()
    assert sweep.strip_review_markup(body) == expected


def test_strip_review_markup_drops_a_finding_type_badge_row() -> None:
    badge = (
        '<picture><source media="(prefers-color-scheme: dark)" '
        'srcset="https://img.shields.io/badge/Edge%20case-6e7681?style=flat">'
        '<img alt="Edge case" '
        'src="https://img.shields.io/badge/Edge%20case-57606a?style=flat"></picture>'
    )
    assert sweep.strip_review_markup(f"{badge}\n\n{BODY}") == DESCRIPTION
    legacy = f"🟠 {DESCRIPTION}\n\n---\n*Faire Review (AI)* · feedback\n"
    assert sweep.strip_review_markup(f"{badge}\n\n{legacy}") == f"🟠 {DESCRIPTION}"
    two_rows = (
        f"{badge}\n\n<kbd>P2</kbd> <kbd>kotlin-testing</kbd>\n\n"
        "> [!WARNING]\n> Lead.\n\n---\n*Faire Review (AI)* · feedback\n"
    )
    assert sweep.strip_review_markup(two_rows) == "Lead."


def test_strip_review_markup_drops_a_pr_bot_badge_row() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "description": DESCRIPTION,
            "severity": 0.5,
            "finding_type": "edge_case",
        },
        badge_base_url="https://pr-bot.faire.team",
    )
    assert body.startswith("<a href=")
    assert "https://pr-bot.faire.team/badge/v1/" in body
    assert sweep.strip_review_markup(body) == DESCRIPTION


def test_strip_review_markup_truncates() -> None:
    excerpt = sweep.strip_review_markup("x" * (sweep.EXCERPT_CHARS + 50))
    assert len(excerpt) == sweep.EXCERPT_CHARS
    assert excerpt.endswith("…")


def test_seeded_thumbs_down_is_not_human() -> None:
    plan = sweep.build_plan(_rows("kotlin-testing", posted=5, thumbs_down=0))
    assert plan["skills"] == []
    assert plan["totals"] == {
        "posted": 5,
        "thumbs_down": 0,
        "triggered_skills": 0,
        "escalated_stages": 0,
    }


def test_triggers_on_count_and_rate() -> None:
    plan = sweep.build_plan(_rows("kotlin-testing", posted=30, thumbs_down=3))
    skill = _skill(plan, "kotlin-testing")
    assert skill["triggered"] is True
    assert skill["source"] == "skill"
    assert skill["trigger_reason"] == "human 👎 3 >= 2 and rate 10% >= 10%"
    assert skill["posted"] == 30
    assert skill["repos"] == {"Faire/backend": 30}
    assert [c["url"] for c in skill["comments"]] == [
        "https://github.com/Faire/backend/pull/100#discussion_r3",
        "https://github.com/Faire/backend/pull/100#discussion_r2",
        "https://github.com/Faire/backend/pull/100#discussion_r1",
    ]
    assert skill["comments"][0]["excerpt"] == DESCRIPTION
    assert "generated_at" in plan


def test_needs_both_the_count_and_the_rate() -> None:
    plan = sweep.build_plan(_rows("launch-xp", posted=20, thumbs_down=2))
    assert _skill(plan, "launch-xp")["triggered"] is True

    plan = sweep.build_plan(_rows("launch-xp", posted=21, thumbs_down=2))
    assert _skill(plan, "launch-xp")["triggered"] is False

    plan = sweep.build_plan(_rows("launch-xp", posted=5, thumbs_down=1))
    assert _skill(plan, "launch-xp")["triggered"] is False

    plan = sweep.build_plan(
        _rows("launch-xp", posted=10, thumbs_down=2), min_thumbs_down=3
    )
    assert _skill(plan, "launch-xp")["triggered"] is False


@pytest.mark.parametrize("skill_id", ["cursor_review", "codex_review", None])
def test_non_skill_ids_are_reported_but_never_triggered(skill_id: str | None) -> None:
    plan = sweep.build_plan(_rows(skill_id, posted=300, thumbs_down=40))
    skill = _skill(plan, skill_id or sweep.UNATTRIBUTED_SKILL)
    assert skill["source"] == (
        "unattributed" if skill_id is None else "orchestrator_stage"
    )
    assert skill["triggered"] is False
    assert skill["thumbs_down"] == 40


@pytest.mark.parametrize("skill_id", ["cursor_review", "codex_review"])
def test_orchestrator_stage_over_threshold_is_escalated(skill_id: str) -> None:
    plan = sweep.build_plan(_rows(skill_id, posted=300, thumbs_down=40))
    stage = _skill(plan, skill_id)
    assert stage["escalated"] is True
    assert stage["trigger_reason"] == "human 👎 40 >= 2 and rate 13% >= 10%"
    assert plan["totals"]["escalated_stages"] == 1
    assert plan["totals"]["triggered_skills"] == 0


def test_orchestrator_stage_below_threshold_is_not_escalated() -> None:
    plan = sweep.build_plan(_rows("cursor_review", posted=30, thumbs_down=1))
    stage = _skill(plan, "cursor_review")
    assert stage["escalated"] is False
    assert stage["trigger_reason"] is None


def test_unattributed_is_never_escalated() -> None:
    plan = sweep.build_plan(_rows(None, posted=300, thumbs_down=40))
    entry = _skill(plan, sweep.UNATTRIBUTED_SKILL)
    assert entry["escalated"] is False
    assert entry["trigger_reason"] is None


def test_skills_sorted_triggered_first() -> None:
    rows = (
        _rows("cursor_review", posted=300, thumbs_down=40, start=1)
        + _rows("kotlin-testing", posted=30, thumbs_down=3, start=1000)
        + _rows("launch-xp", posted=5, thumbs_down=1, start=2000, repo="Faire/frontend")
    )
    plan = sweep.build_plan(rows)
    assert [s["skill_id"] for s in plan["skills"]] == [
        "kotlin-testing",
        "cursor_review",
        "launch-xp",
    ]
    assert plan["totals"] == {
        "posted": 335,
        "thumbs_down": 44,
        "triggered_skills": 1,
        "escalated_stages": 1,
    }


def test_render_summary_lists_triggered_comments() -> None:
    rows = _rows("kotlin-testing", posted=30, thumbs_down=3) + _rows(
        "cursor_review", posted=30, thumbs_down=1, start=500
    )
    plan = sweep.build_plan(rows)
    plan["window"] = sweep.day_window(1, now=NOW)
    summary = sweep.render_summary(plan)
    assert (
        "## Faire Review 👎 sweep — comments created 2026-10-21T04:00:00 to 2026-10-22T04:00:00 UTC "
        "(1 day(s) ending at midnight America/New_York)" in summary
    )
    assert (
        "4 human 👎 on 60 posted comments; 1 skill(s) triggered, "
        "0 orchestrator stage(s) escalated." in summary
    )
    assert (
        "Trigger: ≥2 human 👎 and a 👎 rate ≥10% (per-day count × 1 workday(s))."
        in summary
    )
    assert (
        "| `kotlin-testing` | 30 | 3 | 10.0% | human 👎 3 >= 2 and rate 10% >= 10% |"
        in summary
    )
    assert "| `cursor_review` | 30 | 1 | 3.3% | orchestrator stage |" in summary
    assert "### `kotlin-testing`" in summary
    assert "### `cursor_review`" not in summary
    assert (
        f"- https://github.com/Faire/backend/pull/100#discussion_r1: {DESCRIPTION}"
        in summary
    )


def test_render_summary_lists_escalated_stage_comments() -> None:
    plan = sweep.build_plan(_rows("cursor_review", posted=30, thumbs_down=3))
    plan["window"] = sweep.day_window(1, now=NOW)
    summary = sweep.render_summary(plan)
    assert "1 orchestrator stage(s) escalated." in summary
    assert (
        "| `cursor_review` | 30 | 3 | 10.0% | "
        "escalated: human 👎 3 >= 2 and rate 10% >= 10% |" in summary
    )
    assert (
        "### `cursor_review` (orchestrator stage: run `improve-faire-review` on these by hand)"
        in summary
    )
    assert "- https://github.com/Faire/backend/pull/100#discussion_r1: " in summary


def test_main_offline_round_trip(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    rows_path = tmp_path / "rows.json"
    rows_path.write_text(
        json.dumps(
            {
                "window": sweep.day_window(1, now=NOW),
                "rows": _rows("kotlin-testing", posted=20, thumbs_down=2),
            }
        )
    )
    plan_path = tmp_path / "plan.json"

    rc = sweep.main(
        [
            "--rows-json",
            str(rows_path),
            "--plan-out",
            str(plan_path),
            "--min-thumbs-down",
            "2",
        ]
    )

    assert rc == 0
    plan = json.loads(plan_path.read_text())
    assert plan["window"] == {
        "start": "2026-10-21T04:00:00",
        "end": "2026-10-22T04:00:00",
        "days": 1,
        "workdays": 1,
        "timezone": "America/New_York",
    }
    assert plan["thresholds"]["min_thumbs_down"] == 2
    assert plan["thresholds"]["per_day"] == {"min_thumbs_down": 2}
    assert plan["skills"][0]["triggered"] is True
    assert capsys.readouterr().out == sweep.render_summary(plan)


def test_main_scales_thresholds_by_window_days(tmp_path: Path) -> None:
    rows_path = tmp_path / "rows.json"
    rows_path.write_text(
        json.dumps(
            {
                "window": sweep.day_window(3, now=NOW),
                "rows": _rows("kotlin-testing", posted=90, thumbs_down=4),
            }
        )
    )
    plan_path = tmp_path / "plan.json"
    assert (
        sweep.main(["--rows-json", str(rows_path), "--plan-out", str(plan_path)]) == 0
    )
    plan = json.loads(plan_path.read_text())
    assert plan["thresholds"]["min_thumbs_down"] == 6
    assert plan["thresholds"]["per_day"] == {"min_thumbs_down": 2}
    assert plan["skills"][0]["thumbs_down"] == 4
    assert plan["skills"][0]["triggered"] is False


def test_connect_requires_credentials(monkeypatch: pytest.MonkeyPatch) -> None:
    for name in ("SNOWFLAKE_ACCOUNT", "SNOWFLAKE_USER", "SNOWFLAKE_KEY_CONTENT"):
        monkeypatch.delenv(name, raising=False)
    with pytest.raises(
        RuntimeError, match="SNOWFLAKE_ACCOUNT, SNOWFLAKE_USER, SNOWFLAKE_KEY_CONTENT"
    ):
        sweep.connect_to_snowflake()


def test_strip_review_markup_reads_a_p3_comment_without_an_alert() -> None:
    body = (
        "<kbd>P3</kbd> <kbd>kotlin-testing</kbd>\n\n"
        "**The test name does not say what it checks.**\n\n"
        "It is called `test1`.\n\n"
        "> Rename it after the behavior.\n"
    )

    assert sweep.strip_review_markup(body) == (
        "**The test name does not say what it checks.**\n\n"
        "It is called `test1`.\n\n"
        "Rename it after the behavior."
    )


def test_strip_review_markup_opens_a_collapsed_description(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setattr(sweep, "EXCERPT_CHARS", 2000)
    details = "The read is on line 3.\n\n> foo is null\n\n" + "x" * 400
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "severity": 0.5,
            "problem_summary": "`foo` is read before it is assigned.",
            "problem_details": details,
            "action": "Assign `foo` first.",
        }
    )

    assert "<details>" in body
    assert sweep.strip_review_markup(body) == (
        "**Problem:** `foo` is read before it is assigned.\n\n"
        f"**Description:** {details}\n\n"
        "**Suggested action:** Assign `foo` first."
    )


def test_strip_review_markup_unquotes_only_the_action() -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "severity": 0.5,
            "problem_summary": "`foo` is read before it is assigned.",
            "problem_details": (
                "The log says:\n\n> foo is null\n\n~~~\n```\n> kept\n~~~"
            ),
            "action": "Assign `foo` first.",
        }
    )

    assert sweep.strip_review_markup(body) == (
        "**Problem:** `foo` is read before it is assigned.\n\n"
        "**Description:** The log says:\n\n> foo is null\n\n~~~\n```\n> kept\n~~~\n\n"
        "**Suggested action:** Assign `foo` first."
    )


@pytest.mark.parametrize(
    "severity,summary",
    [
        (0.5, "`foo` may be read before it is assigned."),
        (0.25, "**`foo` may be read before it is assigned.**"),
    ],
)
@pytest.mark.parametrize("badge_base_url", [None, "https://pr-bot.faire.team"])
def test_strip_review_markup_drops_a_row_with_the_low_confidence_badge(
    severity: float, summary: str, badge_base_url: str | None
) -> None:
    body = post_github_comments._format_comment_body(
        {
            "id": "f-1",
            "skill_id": "kotlin-testing",
            "problem_summary": "`foo` may be read before it is assigned.",
            "action": "Assign `foo` first.",
            "severity": severity,
            "confidence": 0.2,
            "finding_type": "edge_case",
        },
        badge_base_url=badge_base_url,
    )
    # On shields the type is the right part of the priority badge.
    assert body.count("<picture>") == (4 if badge_base_url else 3)
    assert "low-confidence" in body
    assert ("/badge/v1/warning/low-confidence." in body) is bool(badge_base_url)
    assert sweep.strip_review_markup(body) == (
        f"**Problem:** {summary}\n\n**Suggested action:** Assign `foo` first."
    )
