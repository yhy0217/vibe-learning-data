"""
Mock engine for faire-promptfoo-provider.

This module provides the :class:`MockEngine` that loads pre-recorded YAML
fixture files and replaces real MCP tool implementations with mock callables
during agent execution.  This enables deterministic, offline enactment testing
without live MCP server connections.

Fixture file format::

    metadata:                         # optional — any unknown top-level keys
      recorded_at: "2026-03-03T18:10:00Z"
      recorded_cli_invocation: "faire-bot --record-tools ..."
    tool_mocks:                       # required top-level key
      - server: github
        tool: create_pull_request
        input_match: { repo: "Faire/shared-eng" }   # optional input filter
        output: { "url": "https://github.com/...", "number": 42 }
      - server: slack
        tool: post_message
        output: { "ok": true, "ts": "1234567890.123456" }

Mock resolution rules:

1. If exactly one entry matches both ``server``/``tool`` *and* ``input_match``
   → return its ``output``.
2. If multiple ``input_match`` entries match the same call
   → raise :class:`MockNotFoundError` with "Ambiguous mock match".
3. If no ``input_match`` entry matches but exactly one default entry (without
   ``input_match``) exists → return the default ``output``.
3a. If multiple default entries exist for the same ``server``/``tool``
   → raise :class:`MockNotFoundError` with "Ambiguous default mock".
4. If no entry matches at all
   → raise :class:`MockNotFoundError` with "No mock found for tool: …".

Scope note:
    This module only *replays* recorded mocks.  Recording is handled
    separately by ``faire-bot --record-tools``.
    File-system tools (``read_file``, ``write_file``, etc.) are provided
    natively by :class:`~langchain_community.agent_toolkits.FileManagementToolkit`
    and need not be included in fixture files.
"""

from __future__ import annotations

import json
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import yaml
from langchain_core.tools import StructuredTool

# ---------------------------------------------------------------------------
# Exceptions
# ---------------------------------------------------------------------------


class MockNotFoundError(Exception):
    """Raised when a tool call has no matching mock in the loaded fixture.

    This exception is intentionally *not* caught inside the provider — it
    propagates as a test failure, which is the desired behaviour for strict
    mock-only mode (no fallback to real MCP servers).
    """


# ---------------------------------------------------------------------------
# Internal data structures
# ---------------------------------------------------------------------------


@dataclass
class MockEntry:
    """A single parsed mock entry from a fixture file."""

    server: str
    """MCP server name, e.g. ``"github"``."""

    tool: str
    """Tool name within the server, e.g. ``"create_pull_request"``."""

    input_match: dict[str, Any] | None
    """Optional subset of input key-value pairs that must all be present and
    equal in the tool call arguments for this entry to match.  ``None`` means
    the entry is a *default* mock that matches any arguments."""

    output: Any
    """The pre-recorded output to return when this mock is selected.  May be
    any JSON-serialisable value (dict, list, str, …)."""


# ---------------------------------------------------------------------------
# LangChain schema helpers
# ---------------------------------------------------------------------------

# LangChain's BaseTool._to_args_and_kwargs short-circuits to ``({},)`` when
# args_schema is a BaseModel with *no declared fields* — so an empty
# ``extra="allow"`` model silently drops every tool argument and breaks
# input_match. A JSON-schema dict avoids that path and forwards args as-is.
_ANY_ARGS_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {},
    "additionalProperties": True,
}


# ---------------------------------------------------------------------------
# Main engine
# ---------------------------------------------------------------------------


class MockEngine:
    """Loads and replays tool mocks from a YAML fixture file.

    Usage::

        engine = MockEngine.from_yaml("tests/fixtures/mocks.yaml")
        tools = engine.as_langchain_tools()
        agent = create_agent(llm, tools)

        # After the agent runs, translate mock tool names back to fixture form
        # and flag them as mocked in the trace.
        extract_tool_calls(response, collector, engine.as_tool_name_map())
    """

    def __init__(self, mocks: list[MockEntry]) -> None:
        """Initialise the engine with a pre-parsed list of mock entries.

        Args:
            mocks: Ordered list of :class:`MockEntry` instances.  Earlier
                   entries take no precedence — resolution always uses the
                   specificity rules documented in the module docstring.
        """
        self._mocks: list[MockEntry] = mocks

    # ------------------------------------------------------------------
    # Construction
    # ------------------------------------------------------------------

    @classmethod
    def from_yaml(cls, path: str | Path) -> MockEngine:
        """Load a fixture YAML file and return a :class:`MockEngine`.

        Unknown top-level keys (e.g. ``metadata``, ``recorded_at``) are
        silently ignored so that fixture files produced by recording tooling
        remain forward-compatible.

        Args:
            path: Filesystem path to the YAML fixture file.

        Returns:
            A :class:`MockEngine` populated with the parsed mock entries.

        Raises:
            FileNotFoundError: If *path* does not exist.
            ValueError: If a ``tool_mocks`` entry is missing the required
                ``server``, ``tool``, or ``output`` fields.
        """
        fixture_path = Path(path)
        raw: dict[str, Any] = yaml.safe_load(fixture_path.read_text(encoding="utf-8"))

        entries_raw: list[dict[str, Any]] = raw.get("tool_mocks", [])
        if entries_raw is None:
            entries_raw = []

        mocks: list[MockEntry] = []
        for i, entry in enumerate(entries_raw):
            for required_field in ("server", "tool", "output"):
                if required_field not in entry:
                    raise ValueError(
                        f"tool_mocks entry {i} is missing required field "
                        f"'{required_field}'"
                    )

            mocks.append(
                MockEntry(
                    server=entry["server"],
                    tool=entry["tool"],
                    input_match=entry.get("input_match"),
                    output=entry["output"],
                )
            )

        return cls(mocks)

    # ------------------------------------------------------------------
    # Resolution
    # ------------------------------------------------------------------

    def resolve(self, server: str, tool: str, args: dict[str, Any]) -> Any:
        """Return the mocked output for a tool call.

        Applies the precedence rules documented in the module docstring.

        Args:
            server: MCP server name (e.g. ``"github"``).
            tool:   Tool name (e.g. ``"create_pull_request"``).
            args:   Arguments dict passed to the tool by the agent.

        Returns:
            The mocked output (any JSON-serialisable value).

        Raises:
            MockNotFoundError: If no matching mock is found, if multiple
                ``input_match`` entries match the same call (ambiguous), or
                if multiple default entries exist for the same tool (ambiguous).
        """
        # Narrow to entries for this server:tool pair.
        candidates = [m for m in self._mocks if m.server == server and m.tool == tool]

        # Separate filtered mocks (have input_match) from default mocks (don't).
        filtered = [m for m in candidates if m.input_match is not None]
        defaults = [m for m in candidates if m.input_match is None]

        # Find all filtered mocks whose input_match is a subset of args.
        matching_filtered = [
            m
            for m in filtered
            if all(args.get(k) == v for k, v in m.input_match.items())  # type: ignore[union-attr]
        ]

        if len(matching_filtered) > 1:
            raise MockNotFoundError(
                f"Ambiguous mock match for tool: {server}:{tool} — "
                f"{len(matching_filtered)} input_match entries matched"
            )

        if len(matching_filtered) == 1:
            return matching_filtered[0].output

        # Fall back to default mock (no input_match) if present.
        # Multiple defaults are also ambiguous — raise rather than silently
        # picking the first, to keep resolution rules symmetric and strict.
        if len(defaults) > 1:
            raise MockNotFoundError(
                f"Ambiguous default mock for tool: {server}:{tool} — "
                f"{len(defaults)} entries without input_match"
            )

        if len(defaults) == 1:
            return defaults[0].output

        raise MockNotFoundError(f"No mock found for tool: {server}:{tool}")

    # ------------------------------------------------------------------
    # LangChain integration
    # ------------------------------------------------------------------

    def as_langchain_tools(self) -> list[StructuredTool]:
        """Return a list of LangChain ``StructuredTool`` instances for the loaded mocks.

        Each unique ``server:tool`` pair in the fixture becomes one
        ``StructuredTool``.  When the agent calls the tool, the closure calls
        :meth:`resolve` to retrieve the mocked output and returns it
        JSON-serialised to a string.

        Trace recording is *not* done here — it is performed centrally by
        :func:`~faire_promptfoo_provider.trace.extract_tool_calls` after the
        agent run completes, using the mapping from :meth:`as_tool_name_map`
        to attribute mocked calls.  Keeping tool construction decoupled from
        trace recording means there is exactly one code path that writes
        :class:`~faire_promptfoo_provider.trace.ToolCallRecord` entries.

        LangChain tool names may not contain ``:``, so each tool name is
        formatted as ``{server}__{tool}`` (double underscore separator).

        Returns:
            Ordered list of ``StructuredTool`` instances, one per unique
            ``server:tool`` pair.
        """
        pairs = list(dict.fromkeys((m.server, m.tool) for m in self._mocks))

        tools: list[StructuredTool] = []
        for server, tool in pairs:
            # Capture loop variables in the closure by default-argument binding.
            def _make_func(
                _server: str = server,
                _tool: str = tool,
            ) -> Callable[..., str]:
                def _func(**kwargs: Any) -> str:
                    output = self.resolve(_server, _tool, kwargs)
                    return output if isinstance(output, str) else json.dumps(output)

                return _func

            tools.append(
                StructuredTool(
                    name=f"{server}__{tool}",
                    description=f"Mocked tool: {server}:{tool}",
                    func=_make_func(),
                    args_schema=_ANY_ARGS_SCHEMA,
                )
            )

        return tools

    def as_tool_name_map(self) -> dict[str, str]:
        """Return a mapping of LangChain tool name → fixture-form tool name.

        Used by :func:`~faire_promptfoo_provider.trace.extract_tool_calls` to
        attribute mocked tool calls in the trace.  For every unique
        ``server``/``tool`` pair in the loaded fixtures, the map contains one
        entry::

            f"{server}__{tool}" → f"{server}:{tool}"

        For example::

            {
                "github__create_pull_request": "github:create_pull_request",
                "slack__post_message": "slack:post_message",
            }

        Returns:
            Dict keyed by LangChain-safe identifier (``server__tool``) with
            fixture-form name (``server:tool``) as the value.
        """
        pairs = dict.fromkeys((m.server, m.tool) for m in self._mocks)
        return {f"{server}__{tool}": f"{server}:{tool}" for server, tool in pairs}
