"""Tests for the recursive ``subagent`` tool integration."""

from __future__ import annotations

import textwrap
import uuid
from pathlib import Path
from typing import Any, Sequence
from unittest.mock import patch

from faire_promptfoo_provider.models import ProviderOptions
from faire_promptfoo_provider.provider import call_api
from langchain_core.language_models.fake_chat_models import GenericFakeChatModel
from langchain_core.messages import AIMessage
from langchain_core.messages.tool import ToolCall
from langgraph.errors import GraphRecursionError


def _tc(name: str, args: dict[str, Any], call_id: str | None = None) -> ToolCall:
    """Build a tool_call dict that matches LangChain's expected shape."""
    return ToolCall(
        name=name,
        args=args,
        id=call_id or str(uuid.uuid4()),
        type="tool_call",
    )


class FakeToolCallingModel(GenericFakeChatModel):
    """Fake chat model that supports ``bind_tools`` for tool-using agents."""

    def bind_tools(self, tools: Sequence[Any], **kwargs: Any) -> "FakeToolCallingModel":
        return self


class _AlwaysTruncatedAgent:
    """Stub agent that always raises GraphRecursionError on invoke."""

    def invoke(self, *_args: Any, **_kwargs: Any) -> dict[str, Any]:
        raise GraphRecursionError("forced truncation")


def _fake_llm(*responses: AIMessage | str) -> FakeToolCallingModel:
    return FakeToolCallingModel(messages=iter(responses))


def _options(*, tool_mocks: str | None = None) -> ProviderOptions:
    config: dict[str, Any] = {"model": "anthropic:claude-haiku-5-5"}
    if tool_mocks is not None:
        config["tool_mocks"] = tool_mocks
    return {"config": config}


def test_subagent_tool_returns_child_output_as_tool_result() -> None:
    """AC1: subagent invocation runs a child agent and returns child output."""
    child_prompt = "Child: respond only with CHILD_OK."
    fake_llm = _fake_llm(
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": child_prompt}, "root_1")]
        ),
        AIMessage(content="CHILD_OK"),
        AIMessage(content="Parent complete."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Use the subagent tool once.", _options(), {})

    assert result["output"] == "Parent complete."
    subagent_trace = [
        t for t in result["metadata"]["trace"] if t["tool_name"] == "subagent"
    ]
    assert len(subagent_trace) == 1
    assert subagent_trace[0]["arguments"] == {"prompt": child_prompt}
    assert subagent_trace[0]["result"] == "CHILD_OK"


def test_subagent_metadata_is_exposed_in_metadata() -> None:
    """AC2: metadata.subagents includes full child records."""
    child_prompt = "Child: respond only with METADATA_OK."
    context: dict[str, Any] = {}
    fake_llm = _fake_llm(
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": child_prompt}, "root_2")]
        ),
        AIMessage(content="METADATA_OK"),
        AIMessage(content="Parent complete."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Use the subagent tool once.", _options(), context)

    entries = result["metadata"]["subagents"]
    assert len(entries) == 1
    entry = entries[0]
    assert set(entry.keys()) == {
        "prompt",
        "output",
        "traces",
        "tool_calls",
        "skill_calls",
        "subagents",
    }
    assert entry["prompt"] == child_prompt
    assert entry["output"] == "METADATA_OK"
    assert isinstance(entry["traces"], list)
    assert isinstance(entry["tool_calls"], list)
    assert isinstance(entry["skill_calls"], list)
    assert entry["subagents"] == []
    assert "subagents" not in context


def test_subagent_metadata_supports_recursive_children() -> None:
    """AC3: a subagent that spawns another subagent is recorded recursively."""
    # Responses are consumed depth-first across recursive invocations:
    # root tool call -> child tool call -> grandchild final -> child final -> root final.
    fake_llm = _fake_llm(
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "level-1"}, "root_3")]
        ),
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "level-2"}, "child_3")]
        ),
        AIMessage(content="level-2-output"),
        AIMessage(content="level-1-output"),
        AIMessage(content="root-output"),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Spawn nested subagents.", _options(), {})

    root_children = result["metadata"]["subagents"]
    assert len(root_children) == 1
    first_child = root_children[0]
    assert first_child["prompt"] == "level-1"
    assert first_child["output"] == "level-1-output"
    assert len(first_child["subagents"]) == 1
    second_child = first_child["subagents"][0]
    assert second_child["prompt"] == "level-2"
    assert second_child["output"] == "level-2-output"
    assert second_child["skill_calls"] == []


def test_subagent_depth_limit_error_is_recorded() -> None:
    """AC4: spawning beyond depth 3 fails with the documented error message."""
    # Depth-first response consumption mirrors recursive execution order.
    fake_llm = _fake_llm(
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "depth-1"}, "root_4")]
        ),
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "depth-2"}, "d1_4")]
        ),
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "depth-3"}, "d2_4")]
        ),
        AIMessage(
            content="", tool_calls=[_tc("subagent", {"prompt": "depth-4"}, "d3_4")]
        ),
        AIMessage(content="depth-3-output"),
        AIMessage(content="depth-2-output"),
        AIMessage(content="depth-1-output"),
        AIMessage(content="root-output"),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Exceed max depth.", _options(), {})

    depth3_entry = result["metadata"]["subagents"][0]["subagents"][0]["subagents"][0]
    assert depth3_entry["prompt"] == "depth-3"
    assert depth3_entry["subagents"] == []
    depth3_subagent_calls = [
        t for t in depth3_entry["traces"] if t["tool_name"] == "subagent"
    ]
    assert len(depth3_subagent_calls) == 1
    assert "Max subagent depth exceeded" in depth3_subagent_calls[0]["result"]


def test_subagent_records_skill_like_tool_calls(tmp_path: Path) -> None:
    """Skill-like tool names are captured in subagent.skill_calls."""
    fixture_path = tmp_path / "skill_mocks.yaml"
    fixture_path.write_text(
        textwrap.dedent(
            """\
            tool_mocks:
              - server: skill
                tool: lookup
                output:
                  status: "ok"
            """
        ),
        encoding="utf-8",
    )

    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("subagent", {"prompt": "invoke skill tool"}, "root_5")],
        ),
        AIMessage(
            content="",
            tool_calls=[_tc("skill__lookup", {"query": "pricing"}, "child_5")],
        ),
        AIMessage(content="child-complete"),
        AIMessage(content="root-complete"),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Run delegated child task.",
            _options(tool_mocks=str(fixture_path)),
            {},
        )

    child_entry = result["metadata"]["subagents"][0]
    assert child_entry["skill_calls"] == [
        {"name": "skill__lookup", "args": {"query": "pricing"}}
    ]


def test_subagent_truncation_sets_root_metadata_truncated() -> None:
    """Delegated child truncation propagates to top-level metadata."""
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("subagent", {"prompt": "child run"}, "root_trunc")],
        ),
        AIMessage(content="root-complete"),
    )

    with (
        patch(
            "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
        ),
        patch(
            "faire_promptfoo_provider.provider.create_react_agent",
            return_value=_AlwaysTruncatedAgent(),
        ),
    ):
        result = call_api("Trigger a delegated child run.", _options(), {})

    assert result["output"] == "root-complete"
    assert result["metadata"]["truncated"] is True


def test_subagent_token_usage_includes_child_runs() -> None:
    """Token usage aggregates root and delegated child runs."""
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("subagent", {"prompt": "child run"}, "root_usage")],
            usage_metadata={"input_tokens": 7, "output_tokens": 3, "total_tokens": 10},
        ),
        AIMessage(
            content="child-complete",
            usage_metadata={"input_tokens": 11, "output_tokens": 5, "total_tokens": 16},
        ),
        AIMessage(
            content="root-complete",
            usage_metadata={"input_tokens": 13, "output_tokens": 2, "total_tokens": 15},
        ),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Trigger a delegated child run.", _options(), {})

    assert result["tokenUsage"] == {"prompt": 31, "completion": 10, "total": 41}
