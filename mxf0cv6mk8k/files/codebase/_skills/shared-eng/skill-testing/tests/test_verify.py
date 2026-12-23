"""Tests for verify.py result rendering and GitHub annotations."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))

import verify  # noqa: E402

WARN_DETAILS = "(warning) [rule-a] first problem\n(warning) [rule-b] second problem"


def test_passing_result_prints_warnings():
    result = verify.VerificationResult("lint", True, "Passed", WARN_DETAILS)
    text = str(result)
    assert "first problem" in text
    assert "second problem" in text


def test_no_annotation_outside_github_actions(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", False)
    result = verify.VerificationResult("lint", True, "Passed", WARN_DETAILS)
    assert result.gh_annotation() is None


def test_passing_result_with_warnings_annotates_each_warning(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    result = verify.VerificationResult(
        "lint", True, "Passed", WARN_DETAILS, skill_path=Path("skills/s")
    )
    assert result.gh_annotation() == (
        "::warning file=skills/s/SKILL.md,title=lint warning::[rule-a] first problem\n"
        "::warning file=skills/s/SKILL.md,title=lint warning::[rule-b] second problem"
    )


def test_clean_pass_has_no_annotation(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    result = verify.VerificationResult("lint", True, "All lint rules passed")
    assert result.gh_annotation() is None


def test_failure_still_annotates_as_error(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    result = verify.VerificationResult(
        "lint", False, "1 error(s)", "[rule-a] broken", skill_path=Path("skills/s")
    )
    assert result.gh_annotation() == (
        "::error file=skills/s/SKILL.md,title=lint failed::[rule-a] broken"
    )


def test_annotation_path_is_relative_to_workspace(monkeypatch, tmp_path):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    monkeypatch.setenv("GITHUB_WORKSPACE", str(tmp_path))
    result = verify.VerificationResult(
        "lint",
        True,
        "Passed",
        "(warning) [rule-a] problem",
        skill_path=tmp_path / ".agents" / "skills" / "s",
    )
    assert result.gh_annotation() == (
        "::warning file=.agents/skills/s/SKILL.md,title=lint warning::"
        "[rule-a] problem"
    )


def test_failure_with_warnings_annotates_each_line(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    result = verify.VerificationResult(
        "lint",
        False,
        "2 error(s), 1 warning(s)",
        "[rule-a] broken\n[rule-b] also broken\n(warning) [rule-c] heads up",
        skill_path=Path("skills/s"),
    )
    assert result.gh_annotation() == (
        "::error file=skills/s/SKILL.md,title=lint failed::[rule-a] broken\n"
        "::error file=skills/s/SKILL.md,title=lint failed::[rule-b] also broken\n"
        "::warning file=skills/s/SKILL.md,title=lint warning::[rule-c] heads up"
    )


def test_failure_without_details_annotates_message(monkeypatch):
    monkeypatch.setattr(verify, "IS_GITHUB_ACTIONS", True)
    result = verify.VerificationResult("lint", False, "Verifier crashed")
    assert result.gh_annotation() == (
        "::error file=SKILL.md,title=lint failed::Verifier crashed"
    )
