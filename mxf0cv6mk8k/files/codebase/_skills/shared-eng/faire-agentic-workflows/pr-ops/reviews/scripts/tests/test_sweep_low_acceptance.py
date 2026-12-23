import json
import logging
import subprocess
from pathlib import Path
from typing import Any

import pytest
import sweep_low_acceptance as sweep


def _rows(
    skill: str, *, accepted: int, rejected: int, other: int = 0, repo: str = "backend"
) -> list[dict]:
    rows = []
    for n, level in enumerate(
        ["full"] * accepted + ["none"] * rejected + [None] * other, start=1
    ):
        rows.append(
            {
                "comment_url": f"https://github.com/Faire/{repo}/pull/{n}#discussion_r{n}",
                "posted_at": f"2026-11-0{1 + n % 5}T12:00:{n % 60:02d}",
                "verdict_actionable": level is not None,
                "verdict_addressed_level": level,
                "source_skill": skill,
                "finding_id": f"f{n}",
                "body": f"Rejected finding {n}" if level == "none" else None,
            }
        )
    return rows


def _skill(plan: dict, skill_id: str) -> dict:
    return next(s for s in plan["skills"] if s["skill_id"] == skill_id)


def test_triggers_at_or_below_half_acceptance() -> None:
    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=10, rejected=10), always_review=set()
    )
    skill = _skill(plan, "kotlin-testing")
    assert skill["triggered"] is True
    assert skill["trigger_reason"] == "acceptance 50% <= 50% over 20 judged"
    assert (skill["posted"], skill["judged"], skill["accepted"]) == (20, 20, 10)
    assert plan["signal"] == "rejected"
    assert plan["totals"]["triggered_skills"] == 1


def test_above_half_acceptance_is_not_triggered() -> None:
    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=11, rejected=9), always_review=set()
    )
    assert _skill(plan, "kotlin-testing")["triggered"] is False
    assert _skill(plan, "kotlin-testing")["comments"] == []


def test_needs_the_posted_floor() -> None:
    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=1, rejected=18), always_review=set()
    )
    assert _skill(plan, "kotlin-testing")["triggered"] is False


def test_always_review_skills_are_left_to_the_nightly_sweep() -> None:
    plan = sweep.build_plan(
        _rows("review-logic-correctness", accepted=1, rejected=30),
        always_review={"review-logic-correctness"},
    )
    skill = _skill(plan, "review-logic-correctness")
    assert (skill["triggered"], skill["always_review"]) == (False, True)


@pytest.mark.parametrize("skill_id", ["cursor_review", "unknown"])
def test_non_skills_are_never_triggered(skill_id: str) -> None:
    plan = sweep.build_plan(
        _rows(skill_id, accepted=1, rejected=30), always_review=set()
    )
    assert _skill(plan, skill_id)["triggered"] is False


def test_needs_the_judged_floor_as_well_as_the_posted_floor() -> None:
    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=2, rejected=2, other=20), always_review=set()
    )
    skill = _skill(plan, "kotlin-testing")
    assert (skill["posted"], skill["judged"], skill["acceptance"]) == (24, 4, 0.5)
    assert skill["triggered"] is False

    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=5, rejected=5, other=10), always_review=set()
    )
    skill = _skill(plan, "kotlin-testing")
    assert (skill["posted"], skill["judged"]) == (20, 10)
    assert skill["triggered"] is True


def test_evidence_is_the_most_recent_rejected_comments_capped() -> None:
    plan = sweep.build_plan(
        _rows("kotlin-testing", accepted=0, rejected=30),
        always_review=set(),
        max_comments=5,
    )
    comments = _skill(plan, "kotlin-testing")["comments"]
    assert len(comments) == 5
    assert [c["created_at"] for c in comments] == sorted(
        (c["created_at"] for c in comments), reverse=True
    )
    assert comments[0]["repo"] == "Faire/backend"
    assert isinstance(comments[0]["pr_number"], int)
    assert comments[0]["excerpt"].startswith("Rejected finding")


def test_always_review_reads_local_and_remote_frontmatter(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    for name, extra in (
        ("broad", "always_review: true\n"),
        ("block", "metadata:\n  subject-reviewer:\n    always_review: true\n"),
        ("narrow", ""),
    ):
        skill = tmp_path / "skills" / name
        skill.mkdir(parents=True)
        (skill / "SKILL.md").write_text(f"---\nname: {name}\n{extra}---\nbody\n")
    assert sweep.local_always_review(tmp_path) == {
        "broad": True,
        "block": True,
        "narrow": False,
    }

    looked_up = []

    def fake_run(args, **kwargs):
        looked_up.append(args[-1])
        text = (
            "---\nname: data-pr-review\nmetadata:\n  subject-reviewer:\n"
            "    always_review: true\n---\nbody\n"
        )
        return subprocess.CompletedProcess(args, 0, text, "")

    monkeypatch.setattr(sweep.subprocess, "run", fake_run)
    rows = (
        _rows("data-pr-review", accepted=1, rejected=30, repo="datascience")
        + _rows("narrow", accepted=1, rejected=30)
        + _rows("tiny", accepted=1, rejected=2, repo="datascience")
    )
    assert sweep.always_review_skills(rows, tmp_path, min_posted=20) == {
        "broad",
        "block",
        "data-pr-review",
    }
    assert looked_up == [
        "repos/Faire/datascience/contents/.agents/skills/data-pr-review/SKILL.md"
    ]


def _raise(exc: BaseException) -> Any:
    raise exc


@pytest.mark.parametrize(
    ("run", "logged"),
    [
        (
            lambda args, **kw: subprocess.CompletedProcess(args, 1, "", "HTTP 404"),
            "HTTP 404",
        ),
        (lambda args, **kw: _raise(FileNotFoundError("gh")), "gh"),
        (lambda args, **kw: _raise(subprocess.TimeoutExpired(args, 30)), "timed out"),
        (
            lambda args, **kw: subprocess.CompletedProcess(
                args, 0, "no frontmatter", ""
            ),
            "no frontmatter",
        ),
    ],
)
def test_an_unreadable_remote_skill_is_logged_and_not_always_review(
    monkeypatch: pytest.MonkeyPatch,
    caplog: pytest.LogCaptureFixture,
    run: Any,
    logged: str,
) -> None:
    monkeypatch.setattr(sweep.subprocess, "run", run)
    with caplog.at_level(logging.WARNING):
        assert sweep.remote_always_review("s", "Faire/backend") is None
    assert "Faire/backend's s" in caplog.text
    assert logged in caplog.text


def test_main_offline_round_trip(
    tmp_path: Path,
    capsys: pytest.CaptureFixture[str],
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    window = {
        "start": "2026-10-27T04:00:00",
        "end": "2026-11-03T05:00:00",
        "days": 7,
        "workdays": 5,
        "timezone": "America/New_York",
    }
    rows_path = tmp_path / "rows.json"
    rows_path.write_text(
        json.dumps(
            {"window": window, "rows": _rows("kotlin-testing", accepted=5, rejected=20)}
        )
    )
    plan_path = tmp_path / "plan.json"
    monkeypatch.setattr(sweep, "remote_always_review", lambda skill, repo: None)
    rc = sweep.main(
        [
            "--rows-json",
            str(rows_path),
            "--plan-out",
            str(plan_path),
            "--skills-root",
            str(tmp_path),
        ]
    )
    assert rc == 0
    plan = json.loads(plan_path.read_text())
    assert plan["window"] == window
    assert _skill(plan, "kotlin-testing")["triggered"] is True
    summary = capsys.readouterr().out
    assert summary == sweep.render_summary(plan)
    assert (
        "| `kotlin-testing` | 25 | 25 | 20.0% | 20 | acceptance 20% <= 50% over 25 judged |"
        in summary
    )
