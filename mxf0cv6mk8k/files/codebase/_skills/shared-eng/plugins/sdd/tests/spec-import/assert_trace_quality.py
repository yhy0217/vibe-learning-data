"""Assert that the spec-import enactment trace includes read, write, and search activity."""

from __future__ import annotations

from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context["providerResponse"]["metadata"]
    trace: list[dict[str, Any]] = metadata.get("trace", [])
    tool_names = [entry.get("tool_name", "") for entry in trace]

    has_read = any("read" in name.lower() for name in tool_names)
    has_write = any("write" in name.lower() for name in tool_names)
    has_search = any(
        name.lower() in {"grep", "glob", "rg"} or "search" in name.lower()
        for name in tool_names
    )

    pass_result = has_read and has_write and has_search
    return {
        "pass": pass_result,
        "score": 1.0 if pass_result else 0.0,
        "reason": (
            f"Trace includes read/write/search tools: {tool_names}"
            if pass_result
            else f"Expected read, write, and search-like calls in trace. Saw: {tool_names}"
        ),
    }
