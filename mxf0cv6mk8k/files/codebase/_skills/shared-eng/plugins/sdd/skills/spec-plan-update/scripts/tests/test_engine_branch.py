"""Tests for Step 6 execution engine branching in SKILL.md."""

from __future__ import annotations

from pathlib import Path


def _skill_text() -> str:
    skill_md = Path(__file__).resolve().parents[2] / "SKILL.md"
    return skill_md.read_text(encoding="utf-8")


def test_engine_branch_orca_executes_mutations() -> None:
    text = _skill_text()
    assert 'execution_engine == "orca"' in text
    # Step 6j executes orca-mutations.json via task edit/delete + add.
    assert "Step 6j" in text
    assert "orca-mutations.json" in text
    assert "faire orca --agent task edit" in text


def test_engine_branch_orca_only_skips_samurai_steps() -> None:
    text = _skill_text()
    assert "skip Steps 6c and 6f" in text
    assert "Steps 6a, 6b, 6d, and 6e run for **both** engines" in text


def test_engine_branch_samurai_keeps_existing_jira_dispatch() -> None:
    text = _skill_text()
    assert 'execution_engine == "samurai"' in text
    assert "6c — JIRA — follow `jira-actions.json`" in text


def test_engine_branch_absent_defaults_to_samurai_path() -> None:
    text = _skill_text()
    assert "execution_engine is absent" in text
    assert "default to the Samurai/JIRA flow" in text


def test_orca_partition_step_documented() -> None:
    text = _skill_text()
    assert "--engine orca" in text
    assert "orca-state-snapshot.json" in text


def test_orca_mutations_handoff_documented() -> None:
    text = _skill_text()
    # apply-proposal.py emits orca-mutations.json under .local/spec-plan-update/
    # (not .local/spec-apply/ as the pre-migration handoff did).
    assert "--out-orca-mutations" in text
    assert ".local/spec-plan-update/orca-mutations.json" in text


def test_validate_step_orca_state_file_override_documented() -> None:
    text = _skill_text()
    # Step 4 should show how to point validate-proposal.py at the orca snapshot.
    assert (
        "--state-file .specs/{spec_id}/.local/spec-plan-update/orca-state-snapshot.json"
        in text
    )


def test_reconciliation_uses_plan_show_cli() -> None:
    text = _skill_text()
    # Migration sanity check: the milestone CLI is gone.
    assert "milestone status" not in text
    assert "milestone load" not in text
    assert "spec-to-milestone" not in text
    # The new plan CLI is referenced.
    assert "plan show" in text
