"""
Type definitions for the faire-promptfoo-provider Promptfoo provider.

This module centralises all data models and TypedDicts used by the provider:
- Promptfoo interface types (``ProviderOptions``, ``ProviderOutput``, ``ProviderMetadata``)
- Internal resolved config (``ModelConfig``)
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Any, Literal, NotRequired, TypedDict

from faire_promptfoo_provider.trace import SubagentTraceDict, ToolCallEntry

# ---------------------------------------------------------------------------
# Promptfoo interface types
# ---------------------------------------------------------------------------


class _ProviderConfig(TypedDict, total=False):
    """Shape of the ``config`` sub-dict in a Promptfoo provider options dict."""

    model: str
    """LangChain ``init_chat_model`` provider/model string,
    e.g. ``"anthropic:claude-haiku-5-5"`` or ``"openai:gpt-4o"``.
    Defaults to ``"anthropic:claude-haiku-5-5"``."""

    sandbox: str
    """Path to a fixture directory that is copied into an isolated temporary
    workspace before agent execution.  Omit to start the agent in an empty
    directory."""

    skill_paths: str | list[str]
    """Path (or list of paths) to skill directories whose ``SKILL.md`` files are
    loaded via ``skills_ref.to_prompt`` and appended to the system prompt as
    XML.  When a list is provided the skills are included in the configured
    order.  Optional — omit to run without a pre-loaded skill context."""

    temperature: float
    """LLM sampling temperature.  Omit to use the model's default; current
    Claude models reject non-default values."""

    max_iterations: int
    """Maximum number of agent iterations (LLM + tool call rounds) before the
    loop is forcibly terminated.  Defaults to ``20``."""

    system_prompt: str
    """Optional system prompt prepended to every agent run.  Skills XML (if
    any) is appended after this prompt so the combined system message reads:
    user instructions first, then skill context."""

    tool_mocks: str
    """Path to a YAML fixture file containing pre-recorded tool mock responses.
    When provided, the provider replaces all real MCP tool implementations with
    mock callables that replay the recorded responses.  Omit to run the agent
    with real tool implementations."""


class ProviderOptions(TypedDict, total=False):
    """Shape of the ``options`` dict Promptfoo passes to ``call_api``."""

    config: _ProviderConfig


class SerializedMessage(TypedDict):
    """A single agent conversation message serialised to a plain dict.

    Used as entries in :attr:`ProviderMetadata.messages`.
    """

    role: Literal["human", "ai", "tool", "unknown"]
    """Message role.  One of ``"human"``, ``"ai"``, ``"tool"``, or
    ``"unknown"`` for unrecognised message types."""

    content: str
    """Text content of the message.  Non-string content is coerced via
    ``str()``."""

    tool_calls: NotRequired[list[ToolCallEntry]]
    """Tool calls requested by this message.  Present only on ``"ai"``
    messages that invoked at least one tool."""

    tool_call_id: NotRequired[str]
    """ID linking a ``"tool"`` result message back to the corresponding
    ``"ai"`` tool-call entry.  Present only on ``"tool"`` messages."""


class ProviderMetadata(TypedDict, total=False):
    """Metadata section of the ``call_api`` return value."""

    runtime: str
    """Identifier for the agent runtime used to execute the skill.
    Always ``"langgraph"`` for this provider."""

    model: str
    """Resolved provider/model string used for this run,
    e.g. ``"anthropic:claude-haiku-5-5"``."""

    sandbox_files: dict[str, str]
    """Mapping of POSIX-style relative paths to UTF-8 text content for every
    text file found in the sandbox after agent execution.  Only present when a
    sandbox was used during the run."""

    sandbox_binary_files: list[str]
    """List of POSIX-style relative paths for files in the sandbox that could
    not be decoded as UTF-8 (i.e. binary files).  Only present when a sandbox
    was used during the run."""

    trace: list[dict[str, Any]]
    """Chronological list of tool call records.  Each entry is a plain dict
    with keys ``tool_name``, ``arguments``, ``result``, and ``timestamp``."""

    loaded_skills: list[str]
    """Paths of skill documents loaded into the agent's system prompt.
    Empty list when no ``skill_paths`` was provided."""

    truncated: bool
    """``True`` when any run in this invocation tree was terminated early.

    Set when the root agent or any delegated subagent hits
    ``max_iterations``/recursion limits before producing a final response.
    """

    messages: list[SerializedMessage]
    """Serialized conversation messages from the agent run.

    Each entry is a :class:`SerializedMessage` dict with ``role`` and
    ``content`` keys, plus optional ``tool_calls`` (AI messages) and
    ``tool_call_id`` (tool-result messages).

    Accessible from Python assertion scripts via
    ``context["providerResponse"]["metadata"]["messages"]``."""

    tool_invocations: list[ToolCallEntry]
    """Simplified tool invocation records for Python assertion scripts.

    Each entry is a :class:`ToolCallEntry` dict with ``name`` and ``args``
    keys.  This is a convenience alias of :attr:`trace` with ``result`` and
    ``timestamp`` omitted so assertion scripts can quickly check *which*
    tools were called and *with what arguments* without filtering the richer
    trace format.

    Accessible from Python assertion scripts via
    ``context["providerResponse"]["metadata"]["tool_invocations"]``."""

    subagents: list[SubagentTraceDict]
    """Recorded subagent executions for this run.

    Each entry includes the prompt passed to the subagent, the subagent's
    final output, complete trace/tool-call metadata (including ``skill_calls``)
    for that subagent, and recursively nested ``subagents`` entries for any
    child subagents it spawned.
    """


class ProviderOutput(TypedDict):
    """Return type for the Promptfoo ``call_api`` entry point."""

    output: str
    metadata: ProviderMetadata
    tokenUsage: dict[str, int] | None
    """Promptfoo-compatible token usage map.

    Optional convenience payload for dashboards and downstream assertions.
    Expected keys are ``prompt``, ``completion``, and ``total`` token counts.
    Aggregated from ``usage_metadata`` on AI messages across the root run and
    all delegated subagent runs where available; defaults to zero counters when
    the model does not emit usage data.
    """


# ---------------------------------------------------------------------------
# Internal types
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class ModelConfig:
    """Resolved provider configuration extracted from Promptfoo options."""

    provider_model: str
    """LangChain ``init_chat_model`` provider/model string,
    e.g. ``"anthropic:claude-haiku-5-5"`` or ``"openai:gpt-4o"``."""

    sandbox: Path | None
    """Path to a fixture directory that is copied into an isolated temporary
    workspace before agent execution.  ``None`` starts the agent in an empty
    directory."""

    skill_paths: list[Path]
    """Ordered list of skill directories whose ``SKILL.md`` files are loaded
    via ``skills_ref.to_prompt`` and appended to the system prompt as XML."""

    temperature: float | None = None
    """LLM sampling temperature.  ``None`` (default) sends no temperature, so the
    model's default applies; current Claude models reject non-default values."""

    max_iterations: int = 20
    """Maximum number of agent iterations (LLM + tool call rounds) before the
    loop is forcibly terminated."""

    system_prompt: str | None = None
    """Optional system prompt prepended to every agent run.  Skills XML (if
    any) is appended after this prompt."""

    tool_mocks: Path | None = None
    """Path to a YAML fixture file of pre-recorded tool responses.  Used by
    ``_run_agent()`` in ``provider.py`` to load a
    :class:`~faire_promptfoo_provider.mock_engine.MockEngine` that replaces real
    MCP tool calls with deterministic mock responses.  ``None`` runs with
    real tool implementations."""
