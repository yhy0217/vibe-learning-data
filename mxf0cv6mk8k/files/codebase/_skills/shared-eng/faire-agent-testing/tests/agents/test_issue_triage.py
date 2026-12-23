"""Contract tests for Brand-pillar engineer assignment in issue_triage."""

from pathlib import Path

import yaml
from verifiers import schema

REPO_ROOT = Path(__file__).parent.parent.parent.parent
PROFILE_PATH = REPO_ROOT / "faire-agentic-workflows" / "issues" / "issue_triage.yaml"
PARSER_SCRIPT = (
    REPO_ROOT
    / "plugins"
    / "brand-pillar-skills"
    / "skills"
    / "recommend-ticket-assignee"
    / "scripts"
    / "parse_product_area_mapping.py"
)
ASSIGN_WRITE_MCPS = {
    "jira:assign_jira_issue",
    "linear:assign_linear_issue",
}
COMMENT_MCPS = {
    "jira:comment_on_jira_issue",
    "linear:comment_on_linear_issue",
}
SKIP_REASONS = (
    "not_brand_pillar",
    "dry_run",
    "already_assigned",
    "needs_routing",
    "low_confidence",
    "no_available_owner",
    "mapping_unavailable",
    "user_unresolved",
)


def _load_profile() -> dict:
    return yaml.safe_load(PROFILE_PATH.read_text())


def test_profile_is_schema_valid() -> None:
    passed, message, details = schema.verify(PROFILE_PATH)
    assert passed, f"Schema validation failed: {message}\n{details}"


def test_does_not_load_read_only_assignee_skill() -> None:
    skill_dirs = _load_profile()["defaults"]["skill_dir"]
    assert skill_dirs == [
        "../../skills/issue-triage-classify-backend",
        "../../skills/issue-triage-classify-frontend",
    ]
    assert not any("recommend-ticket-assignee" in path for path in skill_dirs)


def test_assign_engineer_writes_assignee() -> None:
    operations = _load_profile()["operations"]
    assign_op = operations["assign_engineer"]
    triage_op = operations["triage_ticket"]
    prompt = assign_op["prompt"]

    assert "determine_product_area" in assign_op["depends_on"]
    assert "search_for_duplicates?" in assign_op["depends_on"]
    assert "assign_engineer?" in triage_op["depends_on"]
    assert "should_short_circuit" in assign_op["when"]
    assert "This step **writes the assignee**" in prompt
    assert "linear:assign_linear_issue" in prompt
    assert "jira:assign_jira_issue" in prompt
    assert "FAIRE_PILLAR_BRAND" in prompt
    assert "Follow the `recommend-ticket-assignee` skill" not in prompt
    assert "low_confidence" in prompt
    assert "Do not assign from a low-confidence guess" in prompt
    assert PARSER_SCRIPT.is_file()
    assert "parse_product_area_mapping.py" in prompt


def test_default_allowlist_covers_every_operation_tool() -> None:
    profile = _load_profile()
    default_allowlist = set(profile["defaults"]["enabled_mcps"])
    assert "linear:get_document" in default_allowlist
    assert "linear:list_users" in default_allowlist
    assert "snowflake:snowflake_query" in default_allowlist
    assert ASSIGN_WRITE_MCPS <= default_allowlist

    for name, operation in profile["operations"].items():
        enabled = operation.get("enabled_mcps")
        if not enabled:
            continue
        missing = set(enabled) - default_allowlist
        assert (
            not missing
        ), f"{name} needs tools absent from defaults.enabled_mcps: {missing}"


def test_assign_engineer_can_write_assignee_but_not_comment() -> None:
    enabled = set(_load_profile()["operations"]["assign_engineer"]["enabled_mcps"])
    assert ASSIGN_WRITE_MCPS <= enabled
    assert "linear:get_document" in enabled
    assert "snowflake:snowflake_query" in enabled
    assert not (enabled & COMMENT_MCPS)
    assert "linear:update_linear_issue" not in enabled
    assert "jira:update_jira_issue" not in enabled


def test_triage_ticket_cannot_assign_linear_engineer() -> None:
    triage_op = _load_profile()["operations"]["triage_ticket"]
    enabled = set(triage_op["enabled_mcps"])
    assert "linear:assign_linear_issue" not in enabled
    assert "jira:assign_jira_issue" in enabled
    prompt = triage_op["prompt"]
    assert "Do **not** set the ticket assignee in this step" in prompt
    assert "productArea" in prompt
    assert "Engineer recommended (not assigned)" not in prompt
    assert "assign_engineer.engineer_name" in prompt


def test_assign_engineer_skip_reasons_are_documented() -> None:
    skip_description = _load_profile()["operations"]["assign_engineer"]["outputs"][
        "skip_reason"
    ]["description"]
    for reason in SKIP_REASONS:
        assert reason in skip_description
    assert "duplicate" not in skip_description
    outputs = _load_profile()["operations"]["assign_engineer"]["outputs"]
    assert "engineer_name" in outputs
    assert "engineer_email" in outputs
    assert "recommended_engineer_name" not in outputs
