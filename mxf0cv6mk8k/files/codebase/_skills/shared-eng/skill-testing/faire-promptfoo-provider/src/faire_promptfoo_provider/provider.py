"""
Promptfoo provider for enactment testing.

This module exposes the ``call_api`` entry point that Promptfoo invokes when the
provider is configured as ``python:faire_promptfoo_provider.provider`` in a
``promptfooconfig.yaml``.

The provider:

1. Reads model/sandbox/skill configuration from the Promptfoo options dict.
2. Copies skill packages into the sandbox and generates skill XML via
   ``skills-ref`` with sandbox-relative ``<location>`` paths.
3. Creates an isolated sandbox directory (optionally pre-populated from a
   fixture directory).
4. Instantiates the requested LLM via LangChain's ``init_chat_model``.
5. Runs a LangGraph ``create_agent`` loop with
   :class:`~langchain_community.agent_toolkits.FileManagementToolkit` tools,
   optionally augmented with :class:`~faire_promptfoo_provider.mock_engine.MockEngine`
   tools when ``config.tool_mocks`` is set, plus a ``subagent`` tool that can
   spawn recursive child agents (depth-limited).
6. Captures all tool calls into a :class:`~faire_promptfoo_provider.trace.TraceCollector`.
7. Returns the agent's final response together with trace, sandbox-state, and
   loaded-skills metadata, including nested ``metadata.subagents`` records.
"""

from __future__ import annotations

import asyncio
import shutil
from dataclasses import dataclass
from pathlib import Path
from typing import Any, cast

import jinja2
from dotenv import find_dotenv, load_dotenv
from faire_promptfoo_provider.mock_engine import MockEngine
from faire_promptfoo_provider.models import (
    ModelConfig,
    ProviderMetadata,
    ProviderOptions,
    ProviderOutput,
    SerializedMessage,
    ToolCallEntry,
    _ProviderConfig,
)
from faire_promptfoo_provider.sandbox import sandbox
from faire_promptfoo_provider.subagent import (
    MAX_SUBAGENT_DEPTH,
    SubagentExecutionResult,
    create_subagent_tool,
)
from faire_promptfoo_provider.trace import (
    SubagentTraceDict,
    ToolCallDict,
    TraceCollector,
    extract_skill_calls,
    extract_tool_calls,
)
from langchain.agents import create_agent
from langchain.chat_models import init_chat_model
from langchain_community.agent_toolkits import FileManagementToolkit
from langchain_core.messages import (
    AIMessage,
    BaseMessage,
    HumanMessage,
    SystemMessage,
    ToolMessage,
)
from langchain_core.messages.tool import ToolCall
from langgraph.errors import GraphRecursionError
from langgraph.prebuilt import create_react_agent
from skills_ref import to_prompt as skills_to_prompt
from skills_ref.parser import read_properties


def _serialize_messages(messages: list[BaseMessage]) -> list[SerializedMessage]:
    """Convert LangChain message objects to JSON-serializable dicts.

    Args:
        messages: List of LangChain :class:`~langchain_core.messages.BaseMessage`
            instances produced by the agent run.

    Returns:
        Ordered list of :class:`~faire_promptfoo_provider.models.SerializedMessage`
        dicts suitable for JSON serialisation and consumption by Promptfoo
        Python assertion scripts.
    """
    serialized: list[SerializedMessage] = []
    for msg in messages:
        content = _content_to_text(msg.content)

        if isinstance(msg, HumanMessage):
            serialized.append(SerializedMessage(role="human", content=content))
        elif isinstance(msg, AIMessage):
            tool_calls: list[ToolCall] = msg.tool_calls or []
            entry = SerializedMessage(role="ai", content=content)
            if tool_calls:
                entry["tool_calls"] = [
                    ToolCallEntry(name=tc["name"], args=tc["args"]) for tc in tool_calls
                ]
            serialized.append(entry)
        elif isinstance(msg, ToolMessage):
            entry = SerializedMessage(role="tool", content=content)
            if msg.tool_call_id:
                entry["tool_call_id"] = msg.tool_call_id
            serialized.append(entry)
        else:
            serialized.append(SerializedMessage(role="unknown", content=content))

    return serialized


def _read_model_config(
    options: ProviderOptions,
) -> ModelConfig:
    """Extract provider config keys from the Promptfoo ``options`` dict.

    Args:
        options: The options dict passed by Promptfoo to ``call_api``.

    Returns:
        A :class:`ModelConfig` with all resolved configuration values.
        Missing keys fall back to their documented defaults.
    """
    config: _ProviderConfig = (
        options.get("config", {}) if isinstance(options, dict) else {}
    )
    provider_model: str = config.get("model", "anthropic:claude-haiku-5-5")
    _sandbox = config.get("sandbox")
    # Treat empty or whitespace-only strings as None (no sandbox required)
    sandbox: Path | None = (
        Path(_sandbox)
        if _sandbox and (not isinstance(_sandbox, str) or _sandbox.strip())
        else None
    )
    raw_skill_paths = config.get("skill_paths")
    if raw_skill_paths is None:
        # Auto-detect: if the parent of CWD is a skill directory (contains
        # SKILL.md), default to ".." so tests in <skill>/tests/ pick up the
        # skill without requiring explicit config.
        parent_skill = Path("..") / "SKILL.md"
        skill_paths: list[Path] = [Path("..")] if parent_skill.exists() else []
    elif isinstance(raw_skill_paths, str):
        skill_paths = [Path(raw_skill_paths)]
    else:
        skill_paths = [Path(p) for p in raw_skill_paths]
    _temperature = config.get("temperature")
    temperature: float | None = (
        float(_temperature) if _temperature is not None else None
    )
    max_iterations: int = int(config.get("max_iterations", 20))
    system_prompt: str | None = config.get("system_prompt")
    _tool_mocks = config.get("tool_mocks")
    tool_mocks: Path | None = Path(_tool_mocks) if _tool_mocks else None
    return ModelConfig(
        provider_model=provider_model,
        sandbox=sandbox,
        skill_paths=skill_paths,
        temperature=temperature,
        max_iterations=max_iterations,
        system_prompt=system_prompt,
        tool_mocks=tool_mocks,
    )


def _copy_skills_to_sandbox(skill_paths: list[Path], sandbox_dir: str) -> list[Path]:
    """Copy skill packages into ``<sandbox>/.skills/<name>/``.

    Each skill directory is copied in full (excluding its ``tests/``
    subdirectory) so the agent can read, list, and search skill files using
    its sandboxed file tools.

    Args:
        skill_paths: Resolved skill directories from the provider config.
        sandbox_dir: Absolute path to the active sandbox directory.

    Returns:
        List of sandbox paths where each skill was installed.
    """
    skills_root = Path(sandbox_dir) / ".skills"
    sandbox_paths: list[Path] = []
    for skill_path in skill_paths:
        skill_path = Path(skill_path).resolve()
        props = read_properties(skill_path)
        dest = skills_root / props.name
        shutil.copytree(
            str(skill_path),
            str(dest),
            dirs_exist_ok=True,
            ignore=shutil.ignore_patterns("tests", "tests/*"),
        )
        sandbox_paths.append(dest)
    return sandbox_paths


_SKILLS_PREAMBLE_TEMPLATE = Path(__file__).parent / "skills_preamble.j2"


def _render_skills_preamble(skill_xml: str) -> str:
    """Render the skills preamble template with the given XML.

    Loads ``skills_preamble.j2`` from the package directory and renders it
    via Jinja2, substituting ``{{ skills_xml }}`` with *skill_xml*.

    Args:
        skill_xml: XML string produced by ``skills_ref.to_prompt``.

    Returns:
        Rendered preamble string ready to include in a system prompt.
    """
    template_text = _SKILLS_PREAMBLE_TEMPLATE.read_text(encoding="utf-8")
    return jinja2.Template(template_text).render(skills_xml=skill_xml)


def _build_system_prompt(system_prompt: str | None, skill_xml: str) -> str | None:
    """Combine an optional user-supplied system prompt with skills XML.

    The user-supplied *system_prompt* (if any) comes first; when *skill_xml*
    is non-empty the rendered ``skills_preamble.j2`` template is appended
    after it.  Returns ``None`` when both inputs are empty/falsy.

    Args:
        system_prompt: Optional free-text system prompt from the provider config.
        skill_xml:     XML string produced by ``skills_ref.to_prompt``; may be
                       empty when no skill paths are configured.

    Returns:
        Combined system prompt string, or ``None`` if there is nothing to add.
    """
    parts: list[str] = []
    if system_prompt:
        parts.append(system_prompt)
    if skill_xml:
        parts.append(_render_skills_preamble(skill_xml))
    return "\n\n".join(parts) if parts else None


def _safe_int(value: Any) -> int:
    """Best-effort integer coercion for usage counters."""
    try:
        return int(value)
    except (TypeError, ValueError):
        return 0


def _extract_token_usage(messages: list[BaseMessage]) -> dict[str, int]:
    """Aggregate token usage from AI messages in a provider-agnostic way."""
    prompt_tokens = 0
    completion_tokens = 0

    for msg in messages:
        if not isinstance(msg, AIMessage):
            continue

        usage: dict[str, Any] = {}
        if isinstance(msg.usage_metadata, dict):
            usage = msg.usage_metadata
        else:
            response_metadata = getattr(msg, "response_metadata", None)
            if isinstance(response_metadata, dict):
                maybe_usage = response_metadata.get("usage")
                if isinstance(maybe_usage, dict):
                    usage = maybe_usage

        prompt_tokens += _safe_int(
            usage.get("input_tokens", usage.get("prompt_tokens", 0))
        )
        completion_tokens += _safe_int(
            usage.get("output_tokens", usage.get("completion_tokens", 0))
        )

    return {
        "prompt": prompt_tokens,
        "completion": completion_tokens,
        "total": prompt_tokens + completion_tokens,
    }


def _merge_token_usage(
    left: dict[str, int],
    right: dict[str, int],
) -> dict[str, int]:
    """Return a new token-usage map representing ``left + right``."""
    prompt = _safe_int(left.get("prompt", 0)) + _safe_int(right.get("prompt", 0))
    completion = _safe_int(left.get("completion", 0)) + _safe_int(
        right.get("completion", 0)
    )
    return {
        "prompt": prompt,
        "completion": completion,
        "total": prompt + completion,
    }


def _content_to_text(raw: Any) -> str:
    """Convert message content payloads into readable text."""
    if isinstance(raw, str):
        return raw
    if isinstance(raw, list):
        parts: list[str] = []
        for item in raw:
            if isinstance(item, str):
                parts.append(item)
                continue
            if isinstance(item, dict):
                text = item.get("text")
                if isinstance(text, str):
                    parts.append(text)
        return "\n".join(parts)
    return str(raw)


def _extract_final_output(messages: list[BaseMessage]) -> str:
    """Extract the final non-empty response text from a message transcript."""
    fallback_tool_output = ""
    fallback_ai_output = ""
    for msg in reversed(messages):
        if isinstance(msg, ToolMessage):
            text = _content_to_text(msg.content).strip()
            if text and not fallback_tool_output:
                fallback_tool_output = text
            continue

        if not isinstance(msg, AIMessage):
            continue

        text = _content_to_text(msg.content).strip()
        if not text:
            continue

        if not msg.tool_calls:
            return text

        if not fallback_ai_output:
            fallback_ai_output = text

    if fallback_ai_output:
        return fallback_ai_output

    return fallback_tool_output


@dataclass(frozen=True)
class _AgentRunResult:
    """Container for one complete agent invocation."""

    output: str
    traces: list[ToolCallDict]
    tool_calls: list[ToolCallEntry]
    skill_calls: list[ToolCallEntry]
    subagents: list[SubagentTraceDict]
    messages: list[BaseMessage]
    token_usage: dict[str, int]
    truncated: bool


async def _run_agent(
    prompt: str,
    config: ModelConfig,
    context: dict[str, Any],
) -> ProviderOutput:
    """Execute the LangGraph ReAct agent loop and return a :class:`ProviderOutput`.

    Args:
        prompt: The user prompt string supplied by Promptfoo.
        config: Resolved model/sandbox configuration.

    Returns:
        A :class:`ProviderOutput` dict ready to return to Promptfoo.
    """
    loaded_skills: list[str] = [str(p) for p in config.skill_paths]

    # Instantiate the LLM.  Temperature is sent only when the config sets it:
    # current Claude models reject non-default sampling values.
    llm_kwargs: dict[str, Any] = {}
    if config.temperature is not None:
        llm_kwargs["temperature"] = config.temperature
    llm = init_chat_model(config.provider_model, **llm_kwargs)

    # LangGraph recursion_limit counts *graph node traversals*, not
    # human-visible iterations.  Each "iteration" (LLM call + tool execution)
    # traverses the graph twice (agent node → tools node), so we multiply by 2
    # and add 1 to allow the final response step to complete.
    recursion_limit: int = config.max_iterations * 2 + 1

    with sandbox(config.sandbox) as (sandbox_dir, sandbox_files, sandbox_binary_files):
        # Copy skill packages into the sandbox so the agent can read, list, and
        # search them with its sandboxed file tools.  Pass the resulting sandbox
        # paths to skills_to_prompt so <location> points inside the sandbox.
        sandbox_skill_paths = _copy_skills_to_sandbox(config.skill_paths, sandbox_dir)
        skill_xml = skills_to_prompt(sandbox_skill_paths)
        combined_system = _build_system_prompt(config.system_prompt, skill_xml)

        mock_engine = (
            MockEngine.from_yaml(config.tool_mocks)
            if config.tool_mocks is not None
            else None
        )

        def _run_once(run_prompt: str, depth: int) -> _AgentRunResult:
            collector = TraceCollector()
            run_subagents: list[SubagentTraceDict] = []
            has_truncated_child = False
            child_token_usage = {"prompt": 0, "completion": 0, "total": 0}
            tools = FileManagementToolkit(root_dir=sandbox_dir).get_tools()

            if mock_engine is not None:
                tools = tools + mock_engine.as_langchain_tools()

            def _run_subagent_prompt(
                child_prompt: str, child_depth: int
            ) -> SubagentExecutionResult:
                nonlocal child_token_usage, has_truncated_child
                child_result = _run_once(child_prompt, child_depth)
                has_truncated_child = has_truncated_child or child_result.truncated
                child_token_usage = _merge_token_usage(
                    child_token_usage,
                    child_result.token_usage,
                )
                return SubagentExecutionResult(
                    output=child_result.output,
                    traces=child_result.traces,
                    tool_calls=child_result.tool_calls,
                    skill_calls=child_result.skill_calls,
                    subagents=child_result.subagents,
                )

            tools = tools + [
                create_subagent_tool(
                    execute_subagent=_run_subagent_prompt,
                    current_depth=depth,
                    records=run_subagents,
                    max_depth=MAX_SUBAGENT_DEPTH,
                )
            ]

            # Root runs keep the existing `create_agent` behavior used by this
            # provider. Child runs use `create_react_agent` so subagent
            # recursion follows the expected ReAct message/tool loop semantics.
            agent = (
                create_agent(llm, tools)
                if depth == 0
                else create_react_agent(llm, tools)
            )

            initial_messages: list[BaseMessage] = []
            if combined_system:
                initial_messages.append(SystemMessage(content=combined_system))
            initial_messages.append(HumanMessage(content=run_prompt))

            truncated = False
            try:
                response = agent.invoke(
                    {"messages": initial_messages},
                    config={"recursion_limit": recursion_limit},
                )
            except GraphRecursionError:
                truncated = True
                response = {}

            mock_name_map = (
                mock_engine.as_tool_name_map() if mock_engine is not None else None
            )
            extract_tool_calls(response, collector, mock_name_map)
            response_messages = cast(list[BaseMessage], response.get("messages", []))
            trace_list = collector.to_list()
            tool_calls: list[ToolCallEntry] = [
                ToolCallEntry(name=t["tool_name"], args=t["arguments"])
                for t in trace_list
            ]
            skill_calls = extract_skill_calls(response)
            run_token_usage = _merge_token_usage(
                _extract_token_usage(response_messages),
                child_token_usage,
            )

            return _AgentRunResult(
                output=_extract_final_output(response_messages),
                traces=trace_list,
                tool_calls=tool_calls,
                skill_calls=skill_calls,
                subagents=run_subagents,
                messages=response_messages,
                token_usage=run_token_usage,
                truncated=truncated or has_truncated_child,
            )

        root_result = _run_once(prompt, depth=0)

    # Serialise messages for consumption by Python assertion scripts.
    serialized_messages = _serialize_messages(root_result.messages)

    # tool_invocations is a simplified alias of trace — name + args only —
    # so assertion scripts can check which tools ran without filtering the richer trace.
    tool_invocations: list[ToolCallEntry] = [
        ToolCallEntry(name=t["tool_name"], args=t["arguments"])
        for t in root_result.traces
    ]
    token_usage = root_result.token_usage

    return ProviderOutput(
        output=root_result.output,
        tokenUsage=token_usage,
        metadata=ProviderMetadata(
            runtime="langgraph",
            model=config.provider_model,
            trace=root_result.traces,
            tool_invocations=tool_invocations,
            messages=serialized_messages,
            sandbox_files=sandbox_files,
            sandbox_binary_files=sandbox_binary_files,
            loaded_skills=loaded_skills,
            truncated=root_result.truncated,
            subagents=root_result.subagents,
        ),
    )


def call_api(
    prompt: str,
    options: ProviderOptions,
    context: dict[str, Any],
) -> ProviderOutput:
    """Promptfoo provider entry point.

    Promptfoo calls this function when running evaluations against this provider.

    Config keys (passed via ``options["config"]`` in ``promptfooconfig.yaml``):
        model:          Provider/model string understood by LangChain's
                        ``init_chat_model``, e.g.
                        ``"anthropic:claude-haiku-5-5"``.
                        Defaults to ``"anthropic:claude-haiku-5-5"``.
        sandbox:        Optional path to a filesystem fixture directory to copy
                        into the agent's working directory.
        skill_paths:    Path (or list of paths) to skill directories to inject
                        as the agent's system context via
                        ``skills_ref.to_prompt``.  Multiple skills are included
                        in configured order.
        temperature:    LLM sampling temperature.  Defaults to ``0``.
        max_iterations: Maximum agent iterations before truncation.
                        Defaults to ``20``.
        system_prompt:  Optional system prompt prepended before any
                        ``skill_paths`` XML.  Omit to rely solely on skill
                        context (or to run with no system prompt).
        tool_mocks:     Path to a YAML fixture file of pre-recorded tool
                        responses.  When provided, mock tools are added
                        alongside the ``FileManagementToolkit`` tools so the
                        agent can perform both file I/O and replayed MCP
                        server calls in the same run.

    Args:
        prompt:  The prompt string supplied by Promptfoo.
        options: Promptfoo options dict, including the ``"config"`` sub-dict.
        context: Promptfoo evaluation context dict.

    Returns:
        A :class:`ProviderOutput` dict.
    """
    load_dotenv(find_dotenv(usecwd=True))
    config = _read_model_config(options)
    return asyncio.run(_run_agent(prompt, config, context))
