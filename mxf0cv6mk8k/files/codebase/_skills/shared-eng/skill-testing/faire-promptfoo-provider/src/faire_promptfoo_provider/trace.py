"""
Tool call tracing for the faire-promptfoo-provider provider.

This module provides utilities for collecting and recording tool call events
produced by a LangGraph ReAct agent run.  It pairs ``AIMessage`` tool-call
requests with the corresponding ``ToolMessage`` results to build a
chronological trace that is returned in the provider metadata.
"""

from __future__ import annotations

import time
from collections.abc import Mapping
from dataclasses import dataclass, field
from typing import Any, TypedDict

from langchain_core.messages import AIMessage, ToolMessage
from langchain_core.messages.tool import ToolCall

# ---------------------------------------------------------------------------
# Data structures
# ---------------------------------------------------------------------------


@dataclass
class ToolCallRecord:
    """A single recorded tool invocation."""

    tool_name: str
    """Name of the tool that was called."""

    arguments: dict[str, Any]
    """Arguments passed to the tool, as a plain dict."""

    result: str
    """Stringified output returned by the tool."""

    timestamp: float = field(default_factory=time.monotonic)
    """Monotonic timestamp (seconds) at the moment the record was created.

    Suitable for ordering records chronologically within a single run; not
    meaningful across process restarts."""

    mocked: bool = False
    """``True`` when this tool call was satisfied by a mock fixture rather than
    a real tool implementation.  Always ``False`` for live tool calls."""


class ToolCallDict(TypedDict):
    """JSON-serializable representation of a single :class:`ToolCallRecord`.

    Returned by :meth:`TraceCollector.to_list` and included in provider
    metadata under the ``"trace"`` key.
    """

    tool_name: str
    arguments: dict[str, Any]
    result: str
    timestamp: float
    mocked: bool


class ToolCallEntry(TypedDict):
    """A single tool invocation record (name + args only)."""

    name: str
    args: dict[str, Any]


class SubagentTraceDict(TypedDict):
    """Recorded child-agent execution metadata."""

    prompt: str
    output: str
    traces: list[ToolCallDict]
    tool_calls: list[ToolCallEntry]
    skill_calls: list[ToolCallEntry]
    subagents: list["SubagentTraceDict"]


# ---------------------------------------------------------------------------
# Collector
# ---------------------------------------------------------------------------


class TraceCollector:
    """Accumulates :class:`ToolCallRecord` instances produced during an agent run.

    Usage::

        collector = TraceCollector()
        collector.record("write_file", {"file_path": "out.txt", "text": "hi"}, "File written successfully.")
        records = collector.to_list()
    """

    def __init__(self) -> None:
        self._records: list[ToolCallRecord] = []

    def record(
        self,
        tool_name: str,
        arguments: dict[str, Any],
        result: str,
        mocked: bool = False,
    ) -> None:
        """Append a new tool call record.

        Args:
            tool_name: Name of the tool that was invoked.
            arguments: Arguments dict passed to the tool.
            result:    Stringified return value from the tool.
            mocked:    ``True`` when the call was satisfied by a mock fixture
                       rather than a real tool implementation.  Defaults to
                       ``False``.
        """
        self._records.append(
            ToolCallRecord(
                tool_name=tool_name,
                arguments=arguments,
                result=result,
                mocked=mocked,
            )
        )

    def to_list(self) -> list[ToolCallDict]:
        """Return all collected records as a list of plain JSON-serializable dicts.

        Each dict has the keys ``tool_name``, ``arguments``, ``result``, and
        ``timestamp``.

        Returns:
            Ordered list of tool call dicts (oldest first).
        """
        return [
            ToolCallDict(
                tool_name=r.tool_name,
                arguments=r.arguments,
                result=r.result,
                timestamp=r.timestamp,
                mocked=r.mocked,
            )
            for r in self._records
        ]

    @property
    def count(self) -> int:
        """Number of tool calls recorded so far."""
        return len(self._records)


# ---------------------------------------------------------------------------
# LangGraph message extraction
# ---------------------------------------------------------------------------


def extract_tool_calls(
    agent_response: dict[str, Any],
    collector: TraceCollector,
    mock_name_map: Mapping[str, str] | None = None,
) -> None:
    """Walk LangGraph agent response messages and record every tool invocation.

    LangGraph's ``create_react_agent`` returns a dict with a ``"messages"``
    key containing a list of :class:`~langchain_core.messages.BaseMessage`
    instances.  Tool calls appear as:

    1. An ``AIMessage`` whose ``.tool_calls`` attribute is a non-empty list of
       :class:`~langchain_core.messages.tool.ToolCall` dicts, each with
       ``"name"``, ``"args"``, and ``"id"`` keys.
    2. Immediately followed by one ``ToolMessage`` per tool call, carrying the
       tool's return value in its ``.content`` attribute.

    This function pairs each ``AIMessage`` tool-call entry with its matching
    ``ToolMessage`` result (matched by ``tool_call_id``) and records the pair
    into *collector*.  It is the single source of truth for trace records —
    both live and mocked tool calls flow through this function.

    Mock attribution
    ----------------
    LangChain requires tool names to be valid Python identifiers, so mocked
    tools are registered with the double-underscore form ``server__tool``.
    Fixture files use the more readable ``server:tool`` form.  When
    *mock_name_map* is provided, any tool call whose name appears as a key
    in the map is recorded with:

    - ``mocked=True``
    - ``tool_name`` translated from the LangChain form (``server__tool``)
      back to the fixture form (``server:tool``)

    Tool calls not in the map are recorded as live calls with ``mocked=False``.

    Args:
        agent_response: The dict returned by ``agent.invoke()``.
        collector:      The :class:`TraceCollector` to append records to.
        mock_name_map:  Optional mapping of LangChain tool name
                        (``server__tool``) to fixture-form tool name
                        (``server:tool``) for every mock registered on the
                        agent.  Used to attribute mocked calls in the trace.
                        Defaults to an empty mapping (no mock attribution).
    """
    messages: list[Any] = agent_response.get("messages", [])
    name_map: Mapping[str, str] = mock_name_map or {}

    # Build an index of tool_call_id → ToolMessage for fast lookup.
    tool_messages: dict[str, ToolMessage] = {}
    for msg in messages:
        if isinstance(msg, ToolMessage) and msg.tool_call_id:
            tool_messages[msg.tool_call_id] = msg

    for msg in messages:
        if not isinstance(msg, AIMessage):
            continue
        tool_calls: list[ToolCall] = msg.tool_calls or []
        for tc in tool_calls:
            langchain_name: str = tc["name"]
            arguments: dict[str, Any] = tc["args"]
            tool_call_id: str = tc.get("id") or ""

            # Resolve the result: prefer id-matched ToolMessage, fall back to
            # empty string so the record is still captured.
            result: str = ""
            if tool_call_id and tool_call_id in tool_messages:
                raw = tool_messages[tool_call_id].content
                result = raw if isinstance(raw, str) else str(raw)

            mocked = langchain_name in name_map
            display_name = name_map.get(langchain_name, langchain_name)
            collector.record(display_name, arguments, result, mocked=mocked)


def _is_skill_call(tool_name: str) -> bool:
    """Best-effort classifier for skill-oriented tool calls.

    Naming patterns covered:
    - ``skill...``: direct skill-prefixed tool names
    - ``...__skill...``: server-prefixed names like ``server__skill_action``
    - ``...:skill...``: colon-delimited names like ``server:skill_action``
    """
    lower = tool_name.lower()
    return lower.startswith("skill") or "__skill" in lower or ":skill" in lower


def extract_skill_calls(agent_response: dict[str, Any]) -> list[ToolCallEntry]:
    """Extract skill-like tool calls from agent response messages."""
    messages: list[Any] = agent_response.get("messages", [])
    skill_calls: list[ToolCallEntry] = []
    for msg in messages:
        if not isinstance(msg, AIMessage):
            continue
        for tc in msg.tool_calls or []:
            tool_name = tc["name"]
            if _is_skill_call(tool_name):
                skill_calls.append(
                    ToolCallEntry(name=tool_name, args=tc.get("args", {}))
                )
    return skill_calls
