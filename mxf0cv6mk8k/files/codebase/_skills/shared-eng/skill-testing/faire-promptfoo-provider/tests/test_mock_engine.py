from __future__ import annotations

from pathlib import Path
from typing import Any

import pytest
from faire_promptfoo_provider.mock_engine import (
    MockEngine,
    MockEntry,
    MockNotFoundError,
)
from langchain_core.tools import StructuredTool

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def mock_tool(
    server: str,
    tool: str,
    *,
    input_match: dict[str, Any] | None = None,
    output: Any,
) -> MockEntry:
    """Create a :class:`MockEntry` with the given fields."""
    return MockEntry(server=server, tool=tool, input_match=input_match, output=output)


def _engine(*entries: MockEntry) -> MockEngine:
    """Build a :class:`MockEngine` from :class:`MockEntry` instances."""
    return MockEngine(list(entries))


def _write_yaml(path: Path, content: str) -> Path:
    """Write *content* to *path* and return the path."""
    path.write_text(content, encoding="utf-8")
    return path


# ---------------------------------------------------------------------------
# mock hit returns correct output
# ---------------------------------------------------------------------------


def test_mock_hit_returns_output() -> None:
    """GIVEN a fixture mapping github:create_pull_request to a mock output
    WHEN the agent calls that tool
    THEN the mock output is returned.
    """
    expected = {"url": "https://github.com/Faire/shared-eng/pull/99", "number": 99}
    engine = _engine(mock_tool("github", "create_pull_request", output=expected))

    result = engine.resolve("github", "create_pull_request", {})

    assert result == expected


# ---------------------------------------------------------------------------
# mock miss raises MockNotFoundError
# ---------------------------------------------------------------------------


def test_mock_miss_raises_error() -> None:
    """GIVEN a tool call with no matching mock
    WHEN the agent calls the tool
    THEN MockNotFoundError is raised with the expected message.
    """
    engine = _engine(mock_tool("github", "create_pull_request", output={"ok": True}))

    with pytest.raises(
        MockNotFoundError, match="No mock found for tool: slack:post_message"
    ):
        engine.resolve("slack", "post_message", {})


# ---------------------------------------------------------------------------
# input_match selects the correct mock
# ---------------------------------------------------------------------------


def test_input_match_selects_correct_mock() -> None:
    """GIVEN two mocks for the same tool with different input_match criteria
    WHEN the agent calls with args matching one of them
    THEN the corresponding mock output is returned.
    """
    engine = _engine(
        mock_tool(
            "github",
            "create_pull_request",
            input_match={"repo": "Faire/shared-eng"},
            output={"number": 42, "repo": "shared-eng"},
        ),
        mock_tool(
            "github",
            "create_pull_request",
            input_match={"repo": "Faire/frontend"},
            output={"number": 99, "repo": "frontend"},
        ),
    )

    result = engine.resolve(
        "github",
        "create_pull_request",
        {"repo": "Faire/shared-eng", "title": "Test PR"},
    )

    assert result == {"number": 42, "repo": "shared-eng"}


# ---------------------------------------------------------------------------
# input_match miss falls back to default mock
# ---------------------------------------------------------------------------


def test_input_match_falls_back_to_default() -> None:
    """GIVEN a filtered mock and a default mock for the same tool
    WHEN the agent calls with args that don't match the input_match filter
    THEN the default mock output is returned.
    """
    engine = _engine(
        mock_tool(
            "github",
            "create_pull_request",
            input_match={"repo": "Faire/shared-eng"},
            output={"number": 42},
        ),
        mock_tool(
            "github",
            "create_pull_request",
            # No input_match — this is the default.
            output={"number": 0, "default": True},
        ),
    )

    result = engine.resolve(
        "github", "create_pull_request", {"repo": "Faire/other-repo"}
    )

    assert result == {"number": 0, "default": True}


# ---------------------------------------------------------------------------
# Ambiguous input_match raises MockNotFoundError
# ---------------------------------------------------------------------------


def test_ambiguous_match_raises_error() -> None:
    """GIVEN two input_match entries that both match the same call
    WHEN the agent calls that tool
    THEN MockNotFoundError is raised with an 'Ambiguous' message.
    """
    engine = _engine(
        mock_tool(
            "github",
            "create_pull_request",
            input_match={"repo": "Faire/shared-eng"},
            output={"number": 1},
        ),
        mock_tool(
            "github",
            "create_pull_request",
            # This entry also matches when args contain repo + draft.
            input_match={"repo": "Faire/shared-eng", "draft": True},
            output={"number": 2},
        ),
    )

    with pytest.raises(MockNotFoundError, match="Ambiguous mock match"):
        engine.resolve(
            "github",
            "create_pull_request",
            {"repo": "Faire/shared-eng", "draft": True},
        )


# ---------------------------------------------------------------------------
# Ambiguous default mocks (multiple entries without input_match) raise error
# ---------------------------------------------------------------------------


def test_ambiguous_defaults_raises_error() -> None:
    """GIVEN two default mocks (no input_match) for the same server:tool
    WHEN the agent calls that tool
    THEN MockNotFoundError is raised with an 'Ambiguous default mock' message.
    """
    engine = _engine(
        mock_tool("github", "create_pull_request", output={"number": 1}),
        mock_tool("github", "create_pull_request", output={"number": 2}),
    )

    with pytest.raises(MockNotFoundError, match="Ambiguous default mock"):
        engine.resolve("github", "create_pull_request", {})


# ---------------------------------------------------------------------------
# Unknown YAML top-level keys (metadata, recorded_at, …) are tolerated
# ---------------------------------------------------------------------------


def test_metadata_keys_ignored(tmp_path: Path) -> None:
    """GIVEN a fixture YAML with metadata, recorded_at, recorded_cli_invocation
    WHEN the fixture is loaded
    THEN MockEngine is created without error and mocks are accessible.
    """
    fixture = _write_yaml(
        tmp_path / "mocks.yaml",
        """
metadata:
  recorded_at: "2026-03-03T18:10:00Z"
  recorded_cli_invocation: "faire-bot --record-tools /tmp/mocks.yaml --prompt 'test'"
unknown_future_key:
  - some_value
tool_mocks:
  - server: slack
    tool: post_message
    output:
      ok: true
      ts: "1234567890.123456"
""",
    )

    engine = MockEngine.from_yaml(fixture)
    result = engine.resolve("slack", "post_message", {})

    assert result == {"ok": True, "ts": "1234567890.123456"}


# ---------------------------------------------------------------------------
# from_yaml loads fixture correctly from disk
# ---------------------------------------------------------------------------


def test_from_yaml_loads_fixture(tmp_path: Path) -> None:
    """GIVEN a well-formed YAML fixture file on disk
    WHEN MockEngine.from_yaml() is called
    THEN the engine resolves the mocks correctly.
    """
    fixture = _write_yaml(
        tmp_path / "fixture.yaml",
        """
tool_mocks:
  - server: github
    tool: create_pull_request
    input_match:
      repo: Faire/shared-eng
    output:
      url: "https://github.com/Faire/shared-eng/pull/42"
      number: 42
  - server: slack
    tool: post_message
    output:
      ok: true
""",
    )

    engine = MockEngine.from_yaml(fixture)

    # Check that both mocks are accessible.
    pr_output = engine.resolve(
        "github", "create_pull_request", {"repo": "Faire/shared-eng"}
    )
    assert pr_output["number"] == 42

    slack_output = engine.resolve("slack", "post_message", {})
    assert slack_output == {"ok": True}


# ---------------------------------------------------------------------------
# as_langchain_tools creates StructuredTool instances
# ---------------------------------------------------------------------------


def test_as_langchain_tools_creates_tools() -> None:
    """GIVEN a MockEngine with two distinct server:tool pairs
    WHEN as_langchain_tools() is called
    THEN it returns StructuredTool instances with server__tool name format.
    """
    engine = _engine(
        mock_tool("github", "create_pull_request", output={"number": 1}),
        mock_tool("slack", "post_message", output={"ok": True}),
    )

    tools = engine.as_langchain_tools()

    assert len(tools) == 2
    tool_names = {t.name for t in tools}
    assert tool_names == {"github__create_pull_request", "slack__post_message"}
    assert all(isinstance(t, StructuredTool) for t in tools)


def test_langchain_tool_invoke_forwards_args_to_input_match() -> None:
    """GIVEN a mock with input_match
    WHEN the LangChain StructuredTool is invoked with matching args
    THEN resolve sees those args (not an empty dict) and returns the mock.

    Regression: an empty Pydantic args_schema made LangChain drop all kwargs.
    """
    engine = _engine(
        mock_tool(
            "linear",
            "get_project",
            input_match={"query": "complete-project"},
            output={"id": "complete-project", "name": "Search Relevance Refresh"},
        ),
        mock_tool(
            "linear",
            "get_project",
            input_match={"query": "other-project"},
            output={"id": "other-project"},
        ),
    )
    tools = {t.name: t for t in engine.as_langchain_tools()}

    result = tools["linear__get_project"].invoke({"query": "complete-project"})

    assert '"id": "complete-project"' in result
    assert "Search Relevance Refresh" in result


# ---------------------------------------------------------------------------
# Repeated calls with identical input return the same output
# ---------------------------------------------------------------------------


def test_repeated_calls_return_same_output() -> None:
    """GIVEN a fixture for github:create_pull_request
    WHEN resolve() is called twice with the same arguments
    THEN it returns the same mocked output both times (deterministic replay).
    """
    engine = _engine(
        mock_tool(
            "github",
            "create_pull_request",
            output={
                "number": 42,
                "url": "https://github.com/Faire/shared-eng/pull/42",
            },
        )
    )

    first = engine.resolve(
        "github", "create_pull_request", {"repo": "Faire/shared-eng"}
    )
    second = engine.resolve(
        "github", "create_pull_request", {"repo": "Faire/shared-eng"}
    )

    assert first == second


# ---------------------------------------------------------------------------
# as_tool_name_map returns LangChain-form → fixture-form mapping
# ---------------------------------------------------------------------------


def test_as_tool_name_map_returns_expected_mapping() -> None:
    """GIVEN a MockEngine with multiple server:tool pairs
    WHEN as_tool_name_map() is called
    THEN it returns a dict keyed by LangChain name (server__tool) with
    fixture-form name (server:tool) as the value.
    """
    engine = _engine(
        mock_tool("github", "create_pull_request", output={"number": 1}),
        mock_tool("slack", "post_message", output={"ok": True}),
        # Duplicate server:tool — should collapse into a single map entry.
        mock_tool(
            "github",
            "create_pull_request",
            input_match={"repo": "Faire/frontend"},
            output={"number": 2},
        ),
    )

    name_map = engine.as_tool_name_map()

    assert name_map == {
        "github__create_pull_request": "github:create_pull_request",
        "slack__post_message": "slack:post_message",
    }
