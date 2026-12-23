"""Tests for Faire fixer label timing."""

from pathlib import Path

import pytest
import yaml

REPO_ROOT = Path(__file__).parent.parent.parent.parent
AI_EXECUTOR = REPO_ROOT / "faire-agentic-workflows" / "ai-executor"
ISSUES_DIR = REPO_ROOT / "faire-agentic-workflows" / "issues"
SKILLS = REPO_ROOT / "skills"


def _load_agent(name: str) -> dict:
    with open(AI_EXECUTOR / name) as f:
        return yaml.safe_load(f)


def _load_issues_agent(name: str) -> dict:
    with open(ISSUES_DIR / name) as f:
        return yaml.safe_load(f)


@pytest.mark.parametrize(
    "loader,agent_name",
    [
        (_load_agent, "faire_rca.yaml"),
        (_load_issues_agent, "faire_rca.yaml"),
    ],
    ids=["ai-executor/faire_rca", "issues/faire_rca"],
)
def test_rca_does_not_pass_agentic_testing_as_creation_label(loader, agent_name):
    profile = loader(agent_name)
    prompt = profile["operations"]["try_autofix"]["prompt"]

    assert 'pr_labels: "faire-fixer,autopilot"' in prompt
    assert 'pr_labels: "faire-fixer,agentic-testing,autopilot"' not in prompt
    assert (
        "add `agentic-testing` only after Write PR implementation changes are pushed"
        in prompt
    )


@pytest.mark.parametrize(
    "loader,agent_name",
    [
        (_load_agent, "faire_fixer.yaml"),
        (_load_issues_agent, "faire_fixer.yaml"),
    ],
    ids=["ai-executor/faire_fixer", "issues/faire_fixer"],
)
def test_fixer_splits_creation_labels_from_test_trigger_label(loader, agent_name):
    profile = loader(agent_name)
    prompt = profile["operations"]["run_fix"]["prompt"]
    pr_labels_description = profile["input_schema"]["properties"]["pr_labels"][
        "description"
    ]

    assert "defaults to faire-fixer,autopilot" in pr_labels_description
    assert "do not include agentic-testing here" in pr_labels_description
    assert "default to `faire-fixer,autopilot`" in prompt
    assert "Do not pass `agentic-testing` through PR creation/planning labels" in prompt
    assert (
        "test-trigger label `agentic-testing` must be added only after the Write PR"
        in prompt
    )


@pytest.mark.parametrize(
    "loader,agent_name",
    [
        (_load_agent, "faire_fixer.yaml"),
        (_load_issues_agent, "faire_fixer.yaml"),
    ],
    ids=["ai-executor/faire_fixer", "issues/faire_fixer"],
)
def test_fixer_only_creates_pr_when_human_assigned(loader, agent_name):
    profile = loader(agent_name)
    operations = profile["operations"]

    # The system prompt documents the human-assignee gate.
    system_prompt = profile["defaults"]["system_prompt"]
    assert "AUTO-FIX GATE (HUMAN ASSIGNEE REQUIRED):" in system_prompt

    # A humanAssigned signal is produced during investigation and carried through classification.
    assert "humanAssigned" in operations["persist_investigation_summary"]["prompt"]
    assert "humanAssigned" in operations["classify_difficulty"]["prompt"]

    # run_fix gates the Samurai delegation on humanAssigned before doing anything else.
    run_fix = operations["run_fix"]["prompt"]
    assert "AUTO-FIX GATE — HUMAN ASSIGNEE REQUIRED" in run_fix
    assert "humanAssigned" in run_fix
    assert "If `humanAssigned` is **false**" in run_fix
    assert "If `humanAssigned` is **true**" in run_fix
    assert "No human assignee on the ticket — auto-fix PR skipped." in run_fix
    # When the gate fails the fixer must not run skills or delegate to Samurai.
    assert "do NOT call" in run_fix
    assert "samurai:assign_work_to_samurai" in run_fix

    # The assigned human is coupled to the PR assignee: the same person gates the PR
    # and is assigned to it, and the auto-fix PR is never assigned to a bot.
    assert "IS the PR assignee." in system_prompt
    assert (
        "Never assign the auto-fix PR to `pr-bot@faire.com` or any bot" in system_prompt
    )
    assert "assigneeEmail" in run_fix
    assert "Never assign the auto-fix PR to `pr-bot@faire.com` or any bot" in run_fix
    # classify_difficulty keeps humanAssigned and assigneeEmail consistent.
    assert "assigneeEmail" in operations["classify_difficulty"]["prompt"]


def test_ai_executor_fixer_gate_is_strict_ticket_assignee():
    # The Jira (ai-executor) profile gates strictly on the ticket's own assignee;
    # a pre-resolved assignee_email (e.g. an RCA code-owner) must NOT bypass the gate.
    profile = _load_agent("faire_fixer.yaml")
    system_prompt = profile["defaults"]["system_prompt"]
    persist = profile["operations"]["persist_investigation_summary"]["prompt"]
    run_fix = profile["operations"]["run_fix"]["prompt"]

    assert "the gate depends solely on the ticket's own assignee" in system_prompt
    assert "does NOT satisfy this gate" in run_fix
    assert "does NOT count" in persist

    desc = profile["input_schema"]["properties"]["assignee_email"]["description"]
    assert "does NOT affect the auto-fix gate" in desc


def test_fixer_skills_keep_agentic_testing_out_of_pr_creation_labels():
    for skill_name in ("fixer-generic", "fixer-accessibility"):
        skill = (SKILLS / skill_name / "SKILL.md").read_text()

        assert 'Use only "faire-fixer" and "autopilot"' in skill
        assert (
            'Do not add the test-trigger label "agentic-testing" during planning or scaffold PR creation'
            in skill
        )
        assert (
            'Add "agentic-testing" only after the Write PR implementation changes are committed and pushed'
            in skill
        )
        assert (
            'Pass the labels "faire-fixer", "agentic-testing", and "autopilot"'
            not in skill
        )


def test_fixer_skills_gate_pr_creation_on_human_assignee():
    for skill_name in ("fixer-generic", "fixer-accessibility"):
        skill = (SKILLS / skill_name / "SKILL.md").read_text()

        assert "Check human assignee (auto-fix gate)" in skill
        assert "humanAssigned" in skill
        assert "**Do NOT create a Samurai task.**" in skill
        # The human assignee is used as the PR assignee — never a bot.
        assert "Do NOT substitute `pr-bot@faire.com` or any bot here" in skill
