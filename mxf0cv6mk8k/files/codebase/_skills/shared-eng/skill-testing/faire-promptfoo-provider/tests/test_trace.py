"""
Unit tests for faire_promptfoo_provider.trace.extract_tool_calls.

These tests exercise the LangGraph message-walker in isolation, using hand-built
``AIMessage`` / ``ToolMessage`` sequences that mirror what ``create_react_agent``
produces at runtime.  The focus is trace *attribution*: whether each tool call
is correctly classified as live vs. mocked, and whether mock tool names are
translated from their LangChain form (``server__tool``) back to the fixture
form (``server:tool``).
"""

from __future__ import annotations

from faire_promptfoo_provider.trace import TraceCollector, extract_tool_calls
from langchain_core.messages import AIMessage, ToolMessage


def _ai_tool_call(tool_name: str, args: dict[str, object], call_id: str) -> AIMessage:
    """Build an AIMessage that matches LangChain's expected tool-call shape."""
    return AIMessage(
        content="",
        tool_calls=[
            {
                "name": tool_name,
                "args": args,
                "id": call_id,
                "type": "tool_call",
            }
        ],
    )


# ---------------------------------------------------------------------------
# Mock map → matching calls marked mocked + translated to fixture form
# ---------------------------------------------------------------------------


def test_extract_tool_calls_with_mock_map_marks_and_translates() -> None:
    """GIVEN a response containing one mocked call and one live call
    AND a mock_name_map covering only the mocked call
    WHEN extract_tool_calls is invoked
    THEN the mocked call is recorded as mocked=True with its fixture-form name
    AND the live call is recorded as mocked=False with its raw name.
    """
    response = {
        "messages": [
            _ai_tool_call(
                "github__create_pull_request",
                {"repo": "Faire/shared-eng", "title": "PR title"},
                "mock_1",
            ),
            ToolMessage(content='{"number": 42}', tool_call_id="mock_1"),
            _ai_tool_call(
                "write_file",
                {"file_path": "notes.txt", "text": "done"},
                "live_1",
            ),
            ToolMessage(content="File written", tool_call_id="live_1"),
        ]
    }
    name_map = {
        "github__create_pull_request": "github:create_pull_request",
    }
    collector = TraceCollector()

    extract_tool_calls(response, collector, name_map)

    records = collector.to_list()
    assert len(records) == 2

    mocked = records[0]
    assert mocked["mocked"] is True
    assert mocked["tool_name"] == "github:create_pull_request"
    assert mocked["arguments"] == {"repo": "Faire/shared-eng", "title": "PR title"}
    assert mocked["result"] == '{"number": 42}'

    live = records[1]
    assert live["mocked"] is False
    assert live["tool_name"] == "write_file"


# ---------------------------------------------------------------------------
# Repeated mocked calls → each call produces exactly one record
# ---------------------------------------------------------------------------


def test_extract_tool_calls_repeated_mocked_calls_each_recorded_once() -> None:
    """GIVEN the agent calls the same mock tool twice with different args
    WHEN extract_tool_calls is invoked
    THEN each invocation produces exactly one record and args are preserved.

    This is a regression guard: before unification there was a second,
    inline code path that also recorded mocked calls, producing duplicates.
    """
    response = {
        "messages": [
            _ai_tool_call(
                "github__create_pull_request", {"repo": "Faire/shared-eng"}, "c1"
            ),
            ToolMessage(content='{"number": 1}', tool_call_id="c1"),
            _ai_tool_call(
                "github__create_pull_request", {"repo": "Faire/frontend"}, "c2"
            ),
            ToolMessage(content='{"number": 2}', tool_call_id="c2"),
        ]
    }
    name_map = {
        "github__create_pull_request": "github:create_pull_request",
    }
    collector = TraceCollector()

    extract_tool_calls(response, collector, name_map)

    records = collector.to_list()
    assert len(records) == 2
    assert all(r["mocked"] is True for r in records)
    assert all(r["tool_name"] == "github:create_pull_request" for r in records)
    assert [r["arguments"]["repo"] for r in records] == [
        "Faire/shared-eng",
        "Faire/frontend",
    ]
