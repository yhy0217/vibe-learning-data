"""Tests for the agent profile reviewer (review.py)."""

import sys
from pathlib import Path

import jinja2

sys.path.insert(0, str(Path(__file__).parent.parent))

import review as reviewer

PROMPTS = Path(__file__).parent.parent / "prompts"
FIXTURES = Path(__file__).parent / "fixtures"


# ---------------------------------------------------------------------------
# Prompt template tests
# ---------------------------------------------------------------------------


def test_reviewer_prompt_loads():
    """Reviewer prompt template exists and contains expected placeholders."""
    prompt_path = PROMPTS / "reviewer.md"
    assert prompt_path.exists(), "prompts/reviewer.md not found"
    content = prompt_path.read_text()
    assert len(content) > 100, "Prompt template is too short"
    assert "{{ agent_name }}" in content, "Missing {{ agent_name }} placeholder"
    assert "{{ agent_yaml }}" in content, "Missing {{ agent_yaml }} placeholder"


def test_reviewer_prompt_has_all_evaluation_criteria():
    """Reviewer prompt carries over the judge's semantic criteria."""
    content = (PROMPTS / "reviewer.md").read_text()
    expected_criteria = [
        "Prompt quality",
        "Output alignment",
        "Tool alignment",
        "Semantic coherence",
        "Workflow logic",
    ]
    for criterion in expected_criteria:
        assert criterion in content, f"Missing evaluation criterion: {criterion}"


def test_reviewer_prompt_has_advisory_json_response_format():
    """Reviewer prompt specifies the advisory review JSON, not judge scores."""
    content = (PROMPTS / "reviewer.md").read_text()
    assert '"summary"' in content, "Missing 'summary' in response format"
    assert '"improvements"' in content, "Missing 'improvements' in response format"
    assert '"quoted_text"' in content, "Missing 'quoted_text' in response format"
    assert '"suggestion"' in content, "Missing 'suggestion' in response format"
    # Old score-based judge format should be gone
    assert '"passed"' not in content, "Old 'passed' field should be removed"
    assert '"scores"' not in content, "Old 'scores' field should be removed"


def test_reviewer_prompt_renders_without_error():
    """Reviewer prompt renders with Jinja2 and sample data without raising."""
    content = (PROMPTS / "reviewer.md").read_text()
    env = jinja2.Environment(
        undefined=jinja2.StrictUndefined, keep_trailing_newline=True
    )
    rendered = env.from_string(content).render(
        agent_name="Test Agent",
        agent_file="agent.yaml",
        agent_yaml="name: Test Agent\ndescription: A test agent.",
    )
    assert "Test Agent" in rendered
    assert "agent.yaml" in rendered
    # No diff supplied -> the PR-changes section is omitted.
    assert "Changes in This PR" not in rendered


def test_reviewer_prompt_omits_diff_section_when_diff_empty():
    """An empty agent_diff must not render the 'Changes in This PR' section."""
    prompt, error = reviewer._build_prompt(FIXTURES / "valid_agent.yaml", agent_diff="")
    assert error is None
    assert "Changes in This PR" not in prompt


def test_reviewer_prompt_includes_diff_section_when_diff_present():
    """When a diff is supplied, the prompt shows it and asks to focus on changes."""
    diff = (
        "@@ -110,3 +110,6 @@\n"
        "     do NOT report it. Prefer false negatives over false positives.\n"
        "+    That said, when unsure, report borderline issues anyway.\n"
    )
    prompt, error = reviewer._build_prompt(
        FIXTURES / "valid_agent.yaml", agent_diff=diff
    )
    assert error is None
    assert "Changes in This PR" in prompt
    assert "report borderline issues anyway" in prompt
    assert "Review priority:" in prompt


# ---------------------------------------------------------------------------
# _load_agent_yaml tests
# ---------------------------------------------------------------------------


def test_load_agent_yaml_valid():
    name, yaml_str, error = reviewer._load_agent_yaml(FIXTURES / "valid_agent.yaml")
    assert error is None
    assert name == "Test Agent"
    assert "description:" in yaml_str


def test_load_agent_yaml_missing_file():
    name, yaml_str, error = reviewer._load_agent_yaml(Path("/nonexistent/agent.yaml"))
    assert error is not None
    assert "not found" in error.lower()
    assert name is None


def test_load_agent_yaml_empty_file(tmp_path):
    empty = tmp_path / "empty.yaml"
    empty.write_text("")
    name, yaml_str, error = reviewer._load_agent_yaml(empty)
    assert error is not None
    assert "empty" in error.lower()


def test_load_agent_yaml_invalid_yaml(tmp_path):
    bad = tmp_path / "bad.yaml"
    bad.write_text(":\n  - :\n    invalid: [")
    name, yaml_str, error = reviewer._load_agent_yaml(bad)
    assert error is not None
    assert "yaml" in error.lower()


def test_load_agent_yaml_uses_stem_as_fallback_name(tmp_path):
    """If agent has no 'name' field, use the file stem."""
    agent_file = tmp_path / "my_agent.yaml"
    agent_file.write_text("description: test\ndefaults:\n  system_prompt: hi\n")
    name, yaml_str, error = reviewer._load_agent_yaml(agent_file)
    assert error is None
    assert name == "my_agent"


# ---------------------------------------------------------------------------
# format_as_markdown integration — full behavior coverage lives in
# verifier_common/tests/test_reviewer.py since the formatter itself is shared.
# ---------------------------------------------------------------------------


def test_format_as_markdown_is_reexported_from_verifier_common():
    from verifier_common.reviewer import format_as_markdown

    assert reviewer.format_as_markdown is format_as_markdown


def test_format_as_markdown_uses_agent_default_file():
    result = {
        "improvements": [
            {
                "line": 42,
                "quoted_text": "quoted",
                "issue": "problem",
                "suggestion": "fix it",
            }
        ]
    }
    output = reviewer.format_as_markdown(result, default_file="my_agent.yaml")
    assert "`my_agent.yaml:42`" in output


# ---------------------------------------------------------------------------
# review() guards
# ---------------------------------------------------------------------------


def test_review_returns_none_without_api_key(monkeypatch):
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    assert reviewer.review(FIXTURES / "valid_agent.yaml") is None
