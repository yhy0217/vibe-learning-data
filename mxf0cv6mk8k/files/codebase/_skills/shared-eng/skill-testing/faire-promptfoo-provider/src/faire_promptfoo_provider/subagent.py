"""
Subagent tool support for faire-promptfoo-provider.

This module defines the ``subagent`` tool used by the provider runtime.
The tool delegates execution to a child agent and records a full execution
summary (prompt, output, traces, tool calls, skill-like tool calls, and
nested subagents).
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable

from faire_promptfoo_provider.trace import (
    SubagentTraceDict,
    ToolCallDict,
    ToolCallEntry,
)
from langchain_core.tools import StructuredTool
from pydantic import BaseModel, Field

MAX_SUBAGENT_DEPTH = 3


@dataclass(frozen=True)
class SubagentExecutionResult:
    """Execution payload returned by a child-agent invocation."""

    output: str
    traces: list[ToolCallDict]
    tool_calls: list[ToolCallEntry]
    skill_calls: list[ToolCallEntry]
    subagents: list[SubagentTraceDict]


class _SubagentArgs(BaseModel):
    """Pydantic schema for the ``subagent`` tool."""

    prompt: str = Field(description="Prompt to pass to the spawned subagent.")


def create_subagent_tool(
    *,
    execute_subagent: Callable[[str, int], SubagentExecutionResult],
    current_depth: int,
    records: list[SubagentTraceDict],
    max_depth: int = MAX_SUBAGENT_DEPTH,
) -> StructuredTool:
    """Create the ``subagent`` StructuredTool for a specific run depth.

    Args:
        execute_subagent: Callback that runs a child agent for a prompt/depth.
        current_depth: Current execution depth for the active agent run.
        records: Mutable list where recorded child executions are appended.
        max_depth: Maximum supported child depth. Defaults to ``3``.

    Returns:
        A ``StructuredTool`` named ``subagent``.
    """

    def _run_subagent(prompt: str) -> str:
        if current_depth >= max_depth:
            return "Max subagent depth exceeded"
        result = execute_subagent(prompt, current_depth + 1)
        records.append(
            SubagentTraceDict(
                prompt=prompt,
                output=result.output,
                traces=result.traces,
                tool_calls=result.tool_calls,
                skill_calls=result.skill_calls,
                subagents=result.subagents,
            )
        )
        return result.output

    return StructuredTool(
        name="subagent",
        description=(
            "Spawn a child agent with the same model/tools configuration and "
            "return the child agent's final output."
        ),
        func=_run_subagent,
        args_schema=_SubagentArgs,
    )
