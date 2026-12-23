"""
Tests for Python assertion support in faire_promptfoo_provider.

Verifies that:

1. The provider metadata structure contains ``tool_invocations``,
   ``messages``, and ``sandbox_files`` so that Promptfoo ``type: python``
   assertion scripts can access them via
   ``context["providerResponse"]["metadata"]``.
2. The serialised ``messages`` list captures the correct roles and content
   for every message type (human, ai, tool).
3. The ``tool_invocations`` list is a correctly derived alias of ``trace``
   (name + args only, no result/timestamp).
4. The example ``get_assert`` script in
   ``examples/python-assertion/assert_result.py`` returns the expected
   pass/fail dict for both happy-path and missing-metadata cases.

Design notes
~~~~~~~~~~~~
* ``FakeToolCallingModel`` (duplicated from ``test_provider.py``) drives the
  agent without any real LLM or network access.
* ``init_chat_model`` is patched via ``unittest.mock.patch``.
* ``get_assert`` is imported directly so we can unit-test it without running
  Promptfoo.
"""

from __future__ import annotations

import sys
import uuid
from pathlib import Path
from typing import Any, Sequence
from unittest.mock import patch

import pytest
from faire_promptfoo_provider.models import (
    ProviderOutput,
    SerializedMessage,
    ToolCallEntry,
)
from faire_promptfoo_provider.provider import _serialize_messages, call_api
from langchain_core.language_models.fake_chat_models import GenericFakeChatModel
from langchain_core.messages import AIMessage, ToolMessage
from langchain_core.messages.tool import ToolCall

# ---------------------------------------------------------------------------
# Import the example assertion script from examples/python-assertion/
# ---------------------------------------------------------------------------

_EXAMPLES_DIR = (
    Path(__file__).resolve().parent.parent.parent.parent
    / "skills"
    / "skill-test-authoring"
    / "examples"
    / "python-assertion"
)
sys.path.insert(0, str(_EXAMPLES_DIR))
from assert_result import get_assert  # noqa: E402  (path manipulation above)

# ---------------------------------------------------------------------------
# Test helpers (mirrors test_provider.py)
# ---------------------------------------------------------------------------


def _tc(name: str, args: dict[str, Any], call_id: str | None = None) -> ToolCall:
    """Build a tool_call dict matching LangChain's expected shape."""
    return ToolCall(
        name=name,
        args=args,
        id=call_id or str(uuid.uuid4()),
        type="tool_call",
    )


class FakeToolCallingModel(GenericFakeChatModel):
    """Fake chat model that supports ``create_react_agent``'s ``bind_tools``."""

    def bind_tools(self, tools: Sequence[Any], **kwargs: Any) -> "FakeToolCallingModel":
        return self


def _fake_llm(*responses: AIMessage | str) -> FakeToolCallingModel:
    return FakeToolCallingModel(messages=iter(responses))


def _options(
    model: str = "anthropic:claude-3-haiku-20240307",
    *,
    sandbox: str | None = None,
) -> dict[str, Any]:
    cfg: dict[str, Any] = {"model": model}
    if sandbox is not None:
        cfg["sandbox"] = sandbox
    return {"config": cfg}


def _call(
    fake_llm: FakeToolCallingModel, prompt: str = "do something"
) -> ProviderOutput:
    """Run call_api with a patched LLM and return the result dict."""
    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        return call_api(prompt, _options(), {})


# ---------------------------------------------------------------------------
# AC1 – metadata contains tool_invocations
# ---------------------------------------------------------------------------


def test_metadata_contains_tool_invocations() -> None:
    """GIVEN an agent that calls write_file
    WHEN the loop completes
    THEN metadata["tool_invocations"] is a non-empty list of {name, args} dicts.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc("write_file", {"file_path": "out.txt", "text": "hi"}, "cw1")
            ],
        ),
        AIMessage(content="Done."),
    )

    result = _call(fake_llm)
    invocations = result["metadata"]["tool_invocations"]

    assert isinstance(invocations, list)
    assert len(invocations) == 1
    assert invocations[0]["name"] == "write_file"
    assert invocations[0]["args"] == {"file_path": "out.txt", "text": "hi"}
    # tool_invocations must NOT contain result or timestamp
    assert "result" not in invocations[0]
    assert "timestamp" not in invocations[0]


# ---------------------------------------------------------------------------
# AC1 – metadata contains messages
# ---------------------------------------------------------------------------


def test_metadata_contains_messages() -> None:
    """GIVEN an agent run
    WHEN the loop completes
    THEN metadata["messages"] is a non-empty list of serialised message dicts.
    """
    fake_llm = _fake_llm(AIMessage(content="Hello!"))

    result = _call(fake_llm, prompt="Say hello.")
    messages = result["metadata"]["messages"]

    assert isinstance(messages, list)
    assert len(messages) >= 1  # at least the AI response
    # Every entry must have role and content
    for msg in messages:
        assert "role" in msg
        assert "content" in msg
        assert msg["role"] in ("human", "ai", "tool", "unknown")


def test_metadata_contains_sandbox_files() -> None:
    """GIVEN an agent that writes a file
    WHEN the loop completes
    THEN metadata["sandbox_files"] contains the written file.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc("write_file", {"file_path": "data.txt", "text": "42"}, "cw2")
            ],
        ),
        AIMessage(content="Written."),
    )

    result = _call(fake_llm)
    sandbox_files = result["metadata"]["sandbox_files"]

    assert isinstance(sandbox_files, dict)
    assert "data.txt" in sandbox_files
    assert sandbox_files["data.txt"] == "42"


# ---------------------------------------------------------------------------
# tool_invocations mirrors trace (name + args only)
# ---------------------------------------------------------------------------


def test_tool_invocations_matches_trace_names_and_args() -> None:
    """GIVEN two tool calls
    WHEN the loop completes
    THEN tool_invocations[i] has the same name/args as trace[i].
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("write_file", {"file_path": "a.txt", "text": "A"}, "cw3")],
        ),
        AIMessage(
            content="",
            tool_calls=[_tc("read_file", {"file_path": "a.txt"}, "cr4")],
        ),
        AIMessage(content="Done."),
    )

    result = _call(fake_llm)
    trace = result["metadata"]["trace"]
    invocations = result["metadata"]["tool_invocations"]

    assert len(invocations) == len(trace) == 2
    for inv, tr in zip(invocations, trace):
        assert inv["name"] == tr["tool_name"]
        assert inv["args"] == tr["arguments"]


# ---------------------------------------------------------------------------
# messages role serialisation
# ---------------------------------------------------------------------------


def test_messages_serialize_human_ai_tool_roles() -> None:
    """GIVEN a multi-turn agent run (human → ai w/ tool_call → tool → ai)
    WHEN the loop completes
    THEN the serialised messages contain entries with roles human, ai, and tool.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("write_file", {"file_path": "r.txt", "text": "x"}, "cw5")],
        ),
        AIMessage(content="All done."),
    )

    result = _call(fake_llm, prompt="Write something.")
    messages = result["metadata"]["messages"]

    roles = {m["role"] for m in messages}
    assert "human" in roles, f"Expected 'human' role, got roles: {roles}"
    assert "ai" in roles, f"Expected 'ai' role, got roles: {roles}"
    assert "tool" in roles, f"Expected 'tool' role, got roles: {roles}"


def test_ai_message_with_tool_calls_includes_tool_calls_field() -> None:
    """GIVEN an AIMessage that has tool_calls
    WHEN serialised
    THEN the resulting dict includes a tool_calls list with name and args.
    """
    tc_id = str(uuid.uuid4())
    ai_msg = AIMessage(
        content="",
        tool_calls=[
            {
                "name": "list_directory",
                "args": {"dir_path": "."},
                "id": tc_id,
                "type": "tool_call",
            }
        ],
    )
    serialised = _serialize_messages([ai_msg])

    assert len(serialised) == 1
    entry = serialised[0]
    assert entry["role"] == "ai"
    assert "tool_calls" in entry
    assert entry["tool_calls"][0]["name"] == "list_directory"
    assert entry["tool_calls"][0]["args"] == {"dir_path": "."}


def test_tool_message_includes_tool_call_id() -> None:
    """GIVEN a ToolMessage
    WHEN serialised
    THEN the resulting dict has role='tool' and tool_call_id set.
    """
    tool_msg = ToolMessage(content="file written", tool_call_id="cw99")
    serialised = _serialize_messages([tool_msg])

    assert len(serialised) == 1
    entry = serialised[0]
    assert entry["role"] == "tool"
    assert entry["tool_call_id"] == "cw99"
    assert entry["content"] == "file written"


# ---------------------------------------------------------------------------
# get_assert – example script behaviour
# ---------------------------------------------------------------------------


def _make_context(
    tool_invocations: list[ToolCallEntry] | None = None,
    messages: list[SerializedMessage] | None = None,
    sandbox_files: dict[str, str] | None = None,
) -> dict[str, Any]:
    """Build a minimal Promptfoo context dict for testing get_assert."""
    metadata: dict[str, Any] = {}
    if tool_invocations is not None:
        metadata["tool_invocations"] = tool_invocations
    if messages is not None:
        metadata["messages"] = messages
    if sandbox_files is not None:
        metadata["sandbox_files"] = sandbox_files
    return {"providerResponse": {"metadata": metadata}}


def test_get_assert_can_access_all_metadata_fields() -> None:
    """GIVEN a context with non-empty tool_invocations, messages, and sandbox_files
    WHEN get_assert is called
    THEN it returns pass=True and score=1.0.
    """
    context = _make_context(
        tool_invocations=[{"name": "write_file", "args": {"file_path": "f.txt"}}],
        messages=[{"role": "human", "content": "hello"}],
        sandbox_files={"f.txt": "content"},
    )

    result = get_assert("Agent wrote f.txt.", context)

    assert result["pass"] is True
    assert result["score"] == pytest.approx(1.0)
    assert "All" in result["reason"]


def test_get_assert_returns_failure_when_metadata_missing() -> None:
    """GIVEN a context with empty metadata (no tool_invocations, messages, or sandbox_files)
    WHEN get_assert is called
    THEN it returns pass=False with a descriptive reason.
    """
    context = _make_context(
        tool_invocations=[],
        messages=[],
        sandbox_files={},
    )

    result = get_assert("I didn't do anything.", context)

    assert result["pass"] is False
    assert result["score"] == pytest.approx(0.0)
    assert result["reason"]  # must be non-empty


def test_get_assert_partial_failure() -> None:
    """GIVEN a context with tool_invocations and messages but no sandbox_files
    WHEN get_assert is called
    THEN it returns pass=False with score=2/3 and mentions the missing field.
    """
    context = _make_context(
        tool_invocations=[{"name": "list_directory", "args": {}}],
        messages=[{"role": "ai", "content": "Listed."}],
        sandbox_files={},
    )

    result = get_assert("Listed directory.", context)

    assert result["pass"] is False
    assert result["score"] == pytest.approx(2 / 3)
    assert "sandbox_files" in result["reason"]


# ---------------------------------------------------------------------------
# Empty run edge case
# ---------------------------------------------------------------------------


def test_empty_run_has_empty_tool_invocations_and_messages() -> None:
    """GIVEN a model that returns a direct response without calling any tools
    WHEN the loop completes
    THEN tool_invocations is an empty list and messages still contains the AI entry.
    """
    fake_llm = _fake_llm(AIMessage(content="Direct answer, no tools needed."))

    result = _call(fake_llm, prompt="Just answer.")

    meta = result["metadata"]
    assert meta["tool_invocations"] == []
    assert meta["trace"] == []

    messages = meta["messages"]
    assert isinstance(messages, list)
    ai_msgs = [m for m in messages if m["role"] == "ai"]
    assert len(ai_msgs) >= 1
    assert any("Direct answer" in m["content"] for m in ai_msgs)
