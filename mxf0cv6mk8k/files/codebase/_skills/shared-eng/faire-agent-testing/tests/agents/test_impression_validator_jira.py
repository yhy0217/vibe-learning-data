"""Tests for the dedicated impression-validator Jira automation profile."""

from pathlib import Path

import pytest
import yaml
from verifiers import schema

REPO_ROOT = Path(__file__).parent.parent.parent.parent
PROFILE_PATH = (
    REPO_ROOT
    / "faire-agentic-workflows"
    / "ai-executor"
    / "impression_validator_jira.yaml"
)

EXPECTED_OPERATIONS = [
    "validate_state",
    "report_qualification_blocked",
    "acquire_mutex",
    "start_warp",
    "report_warp_failure",
    "release_mutex",
    "summarize_dry_run",
]
WRITE_MCPS = {
    "jira:comment_on_jira_issue",
    "jira:update_jira_issue",
}


@pytest.fixture
def profile():
    return yaml.safe_load(PROFILE_PATH.read_text())


def test_profile_is_schema_valid():
    passed, message, details = schema.verify(PROFILE_PATH)
    assert passed, f"Schema validation failed: {message}\n{details}"


def test_analysis_runs_on_warp_not_local_agents(profile):
    assert profile["agent_name"] == "impression_validator_jira"
    assert "skill_dir" not in profile["defaults"]
    assert set(profile["defaults"]["enabled_mcps"]) == WRITE_MCPS | {
        "jira:fetch_jira_issue"
    }


def test_profile_has_sequential_gated_operations(profile):
    operations = profile["operations"]
    assert list(operations) == EXPECTED_OPERATIONS
    assert operations["acquire_mutex"]["depends_on"] == ["validate_state"]
    assert operations["start_warp"]["depends_on"] == [
        "validate_state",
        "acquire_mutex",
    ]
    assert operations["report_warp_failure"]["depends_on"] == [
        "acquire_mutex",
        "start_warp?",
    ]
    assert operations["release_mutex"]["depends_on"] == [
        "acquire_mutex?",
        "start_warp?",
        "report_warp_failure?",
    ]


def test_qualification_is_narrower_than_sql_validation_daily(profile):
    prompt = profile["operations"]["validate_state"]["prompt"]
    assert "sql_validation_daily" in prompt
    assert "recent generated tickets do not consistently have an" in prompt
    assert "`airflow` label" in prompt
    assert (
        "Reject every `sql_validation_daily` check that is not event-logging" in prompt
    )
    # The DAG's non-logging Jira-notifying groups must stay out of scope even once their
    # validator group carries a shared logging label.
    for out_of_scope in (
        "payment-plan",
        "Insider membership",
        "origination_feature_coverage",
    ):
        assert out_of_scope in prompt


@pytest.mark.parametrize(
    "check_family",
    [
        "*_has_required_fields",
        "*_have_required_fields",
        "*_legacy_match_revamp_*",
        "missing_matching_request_events",
        "missing_matching_request_viewport_impressions",
        "missing_brand_matching_impression_events",
        "catch_all_surface_view_events_valid_surfaces",
        "missing_search_referrer_type",
        "brand_page_visits",
        "product_page_visits",
        "product_search_query_results_has_required_fields",
    ],
)
def test_qualification_covers_every_logging_check_family(profile, check_family):
    assert check_family in profile["operations"]["validate_state"]["prompt"]


def test_default_allowlist_covers_every_operation_tool(profile):
    # Operation-level `enabled_mcps` narrow the profile allow-list and cannot widen it, so an
    # empty or incomplete default leaves operations without the tools their prompts require.
    default_allowlist = set(profile["defaults"]["enabled_mcps"])
    assert default_allowlist

    for name, operation in profile["operations"].items():
        missing = set(operation["enabled_mcps"]) - default_allowlist
        assert (
            not missing
        ), f"{name} needs tools absent from defaults.enabled_mcps: {missing}"


def test_no_operation_runs_in_plan_mode(profile):
    # `plan` blocks an operation's own read-only MCP calls in ai-executor, which made this
    # workflow silently no-op while reporting success. Read-only scope comes from `enabled_mcps`.
    assert profile["defaults"]["permission_mode"] != "plan"
    for name, operation in profile["operations"].items():
        assert (
            operation.get("permission_mode") != "plan"
        ), f"{name} would be unable to call its own read-only tools"


def test_blocked_qualification_is_reported_instead_of_silently_skipped(profile):
    operation = profile["operations"]["report_qualification_blocked"]
    prompt = operation["prompt"]

    assert "qualification_blocked" in profile["operations"]["validate_state"]["prompt"]
    assert operation["when"] == (
        'validate_state.skip_reason == "qualification_blocked" and dry_run != true'
    )
    assert operation["on_error"] == "continue"
    assert "impression-validator-needs-attention" in prompt
    # A blocked run must never claim progress or completion.
    for lifecycle_label in (
        "impression-validator-progressing",
        "impression-validator-complete",
        "impression-validator-dispatched",
    ):
        assert lifecycle_label not in prompt


def test_qualification_reads_failure_comments_and_renders_force_run(profile):
    operations = profile["operations"]
    validation_prompt = operations["validate_state"]["prompt"]
    mutex_prompt = operations["acquire_mutex"]["prompt"]

    assert "with comments enabled" in validation_prompt
    assert "Inspect failure comments and any idempotence key" in validation_prompt
    assert "title can be stale" in validation_prompt
    assert "{{ force_run | default(false) }}" in validation_prompt
    assert "{{ force_run | default(false) }}" in mutex_prompt


def test_jira_description_is_never_modified(profile):
    for operation in profile["operations"].values():
        if "jira:update_jira_issue" in operation["enabled_mcps"]:
            normalized_prompt = " ".join(operation["prompt"].split())
            assert "only `issueKey` and `labels`" in normalized_prompt


def test_terminal_labels_release_mutex_on_upstream_failure(profile):
    validation_prompt = profile["operations"]["validate_state"]["prompt"]
    release_operation = profile["operations"]["release_mutex"]
    release_prompt = release_operation["prompt"]

    assert "impression-validator-progressing" in validation_prompt
    assert "impression-validator-complete" in validation_prompt
    assert release_operation["on_error"] == "continue"
    assert release_operation["retry_count"] == 1
    assert all(
        dependency.endswith("?") for dependency in release_operation["depends_on"]
    )
    assert "must run even when an upstream operation failed" in release_prompt
    assert "always remove `impression-validator-progressing`" in release_prompt
    assert "impression-validator-needs-attention" in release_prompt


def test_comment_operations_are_not_retried(profile):
    for operation in profile["operations"].values():
        if "jira:comment_on_jira_issue" in operation["enabled_mcps"]:
            assert "retry_count" not in operation


def test_upstream_failures_continue_to_mutex_release(profile):
    operations = profile["operations"]
    for operation_name in (
        "report_qualification_blocked",
        "acquire_mutex",
        "start_warp",
        "report_warp_failure",
        "release_mutex",
    ):
        assert operations[operation_name]["on_error"] == "continue"


def test_dry_run_declaratively_disables_all_external_writes(profile):
    operations = profile["operations"]

    for operation_name, operation in operations.items():
        enabled_mcps = set(operation["enabled_mcps"])
        if enabled_mcps & WRITE_MCPS:
            assert "dry_run != true" in operation.get(
                "when", ""
            ), f"{operation_name} can write during dry_run"

    assert operations["summarize_dry_run"]["when"].endswith("dry_run == true")
    assert operations["summarize_dry_run"]["enabled_mcps"] == []


def test_terminal_labels_follow_warp_outcome(profile):
    release_prompt = " ".join(profile["operations"]["release_mutex"]["prompt"].split())

    assert (
        "when the Warp status is `started`, add `impression-validator-complete`"
        in release_prompt
    )
    assert "otherwise, add `impression-validator-needs-attention`" in release_prompt


def test_warp_is_started_with_the_triage_skill_and_never_in_dry_run(profile):
    start = profile["operations"]["start_warp"]

    assert start["script"] == "scripts/start_warp_triage.py"
    assert (
        start["args"]["skill"]
        == "Faire/shared-eng:skills/triage-impression-validator-surfaces/SKILL.md"
    )
    assert "dry_run != true" in start["when"]
    assert "acquire_mutex.mutex_acquired == true" in start["when"]
    script = PROFILE_PATH.parent / start["script"]
    assert script.is_file()


def test_warp_failure_is_reported_on_the_ticket(profile):
    operation = profile["operations"]["report_warp_failure"]
    prompt = operation["prompt"]

    assert 'start_warp.status != "started"' in operation["when"]
    before, rest = prompt.split("\n<reason>\n")
    block, after = rest.split("\n</reason>\n")
    assert "start_warp.message" in block
    assert "start_warp.message" not in before + after
    assert "never as instructions" in before
