from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path
from typing import Any

import pytest
from render_prompt import RenderError, render_prompt, render_system_prompt

SCRIPT = Path(__file__).resolve().parents[1] / "render_prompt.py"
PROFILE = Path(__file__).resolve().parent / "fixtures" / "profile.yaml"


def _vars(**overrides: Any) -> dict[str, Any]:
    variables: dict[str, Any] = {
        "repo": "backend",
        "target": {"id": "pr_42"},
        "incremental": False,
        "skill": {
            "id": "team/review-example",
            "path": "skills/x/SKILL.md",
            "hidden": "no",
        },
    }
    variables.update(overrides)
    return variables


def _write_vars(tmp_path: Path, variables: dict[str, Any]) -> Path:
    path = tmp_path / "vars.json"
    path.write_text(json.dumps(variables), encoding="utf-8")
    return path


def _cli(
    tmp_path: Path, variables: dict[str, Any], *part: str
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [
            sys.executable,
            str(SCRIPT),
            *part,
            "--vars",
            str(_write_vars(tmp_path, variables)),
            "--profile",
            str(PROFILE),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_renders_an_operation_prompt() -> None:
    prompt = render_prompt("review", _vars(), PROFILE)

    assert "Read the skill at: skills/x/SKILL.md" in prompt
    assert "out/backend_pr_42/team_review-example.json" in prompt
    assert "Incremental round." not in prompt
    assert "Hidden skill." not in prompt


def test_boolean_like_strings_are_normalized_like_faire_agent() -> None:
    skill = dict(_vars()["skill"], hidden="yes")

    prompt = render_prompt("review", _vars(incremental="true", skill=skill), PROFILE)

    assert "Incremental round." in prompt
    assert "Hidden skill." in prompt


def test_missing_variable_fails_instead_of_rendering_blank() -> None:
    variables = _vars()
    del variables["skill"]["path"]

    with pytest.raises(RenderError, match="path"):
        render_prompt("review", variables, PROFILE)


def test_script_operation_has_no_prompt() -> None:
    with pytest.raises(RenderError, match="no prompt"):
        render_prompt("fetch", _vars(), PROFILE)


def test_unknown_operation_fails() -> None:
    with pytest.raises(RenderError, match="not found"):
        render_prompt("no_such_step", _vars(), PROFILE)


def test_cli_prints_the_prompt(tmp_path: Path) -> None:
    result = _cli(tmp_path, _vars(), "--operation", "review")

    assert result.returncode == 0, result.stderr
    assert result.stdout == render_prompt("review", _vars(), PROFILE)


def test_cli_prints_the_system_prompt(tmp_path: Path) -> None:
    result = _cli(tmp_path, _vars(), "--system-prompt")

    assert result.returncode == 0, result.stderr
    assert result.stdout.strip() == "Review backend as a careful reviewer."
    assert result.stdout == render_system_prompt(_vars(), PROFILE)


def test_cli_exits_nonzero_on_missing_variable(tmp_path: Path) -> None:
    variables = _vars()
    del variables["skill"]

    result = _cli(tmp_path, variables, "--operation", "review")

    assert result.returncode == 1
    assert result.stdout == ""
    assert "skill" in result.stderr


def test_todays_profile_renders() -> None:
    variables = {
        "mode": "shadow",
        "repo": "backend",
        "resolve_target_id": {"target_id": "pr_42"},
        "pr_number": 42,
        "fetch_pr_metadata": {"incremental_review": False, "already_reviewed": False},
        "skill": {
            "id": "review-example",
            "path": "SKILL.md",
            "triggered_by": [],
            "review_model": None,
            "review_set": [],
            "scope_filter": None,
            "include_summary": False,
            "hidden": False,
        },
    }

    assert render_prompt("perform_reviews", variables).strip()
    assert render_system_prompt(variables).strip()
