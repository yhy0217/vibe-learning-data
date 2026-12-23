"""Tests for the product_area_triage agent profile."""

from pathlib import Path

import pytest
import yaml
from verifiers import schema

PROFILE_PATH = (
    Path(__file__).parent.parent.parent.parent
    / "faire-agent"
    / "agents"
    / "product_area_triage.yaml"
)

EXPECTED_OPERATIONS = [
    "validate_inputs",
    "gather_tickets",
    "deduplicate",
    "run_rca",
    "classify_and_prioritize",
    "assign",
    "report",
]


@pytest.fixture
def profile():
    with open(PROFILE_PATH) as f:
        return yaml.safe_load(f)


class TestProductAreaTriageProfile:
    def test_schema_valid(self):
        passed, message, details = schema.verify(PROFILE_PATH)
        assert passed, f"Schema validation failed: {message}\n{details}"

    def test_profile_loads(self, profile):
        assert profile is not None
        assert profile["name"] == "Product Area Triage Agent"

    def test_operations_structure(self, profile):
        ops = profile["operations"]

        for op_id in EXPECTED_OPERATIONS:
            assert op_id in ops, f"Missing operation: {op_id}"

        assert ops["gather_tickets"]["depends_on"] == ["validate_inputs"]
        assert "gather_tickets" in ops["deduplicate"]["depends_on"]
        assert "deduplicate" in ops["run_rca"]["depends_on"]
        assert "run_rca" in ops["classify_and_prioritize"]["depends_on"]
        assert "deduplicate" in ops["classify_and_prioritize"]["depends_on"]
        assert "classify_and_prioritize" in ops["assign"]["depends_on"]
        assert "assign" in ops["report"]["depends_on"]
        assert "deduplicate" in ops["report"]["depends_on"]

    def test_delegates(self, profile):
        assert "delegates" in profile
        assert "faire_rca" in profile["delegates"]

    def test_input_schema(self, profile):
        properties = profile["input_schema"]["properties"]

        assert "product_area" in properties
        assert properties["product_area"]["type"] == "string"

        assert "ticket_keys" in properties
        assert properties["ticket_keys"]["type"] == "array"

        assert "engineers" in properties
        assert properties["engineers"]["type"] == "array"

        required = profile["input_schema"].get("required", [])
        assert "engineers" in required

    def test_model_assignments(self, profile):
        ops = profile["operations"]

        assert ops["validate_inputs"]["model"] == "haiku"

        for op_id in ("gather_tickets", "deduplicate", "assign", "report"):
            model = ops[op_id]["model"]
            assert model == "sonnet", f"{op_id} expected sonnet, got {model}"

        for op_id in ("run_rca", "classify_and_prioritize"):
            model = ops[op_id]["model"]
            assert model == "opus", f"{op_id} expected opus, got {model}"

    def test_validate_inputs_uses_epdd_mcp(self, profile):
        validate_op = profile["operations"]["validate_inputs"]
        enabled = validate_op.get("enabled_mcps", [])
        assert "faire-epdd:query_product_areas" in enabled

    def test_gather_tickets_uses_jira_mcps(self, profile):
        gather_op = profile["operations"]["gather_tickets"]
        enabled = gather_op.get("enabled_mcps", [])
        assert "jira:fetch_jira_issue" in enabled
        assert "jira:search_jira_issues" in enabled

    def test_assign_uses_jira_assign_mcp(self, profile):
        assign_op = profile["operations"]["assign"]
        enabled = assign_op.get("enabled_mcps", [])
        assert "jira:assign_jira_issue" in enabled
        assert "jira:update_jira_issue" in enabled

    def test_report_uses_comment_mcp(self, profile):
        report_op = profile["operations"]["report"]
        enabled = report_op.get("enabled_mcps", [])
        assert "jira:comment_on_jira_issue" in enabled
