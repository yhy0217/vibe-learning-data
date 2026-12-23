"""
Integration tests for faire_promptfoo_provider.provider.

These tests exercise the full ``call_api`` stack — including the LangGraph
agent loop, trace capture, sandbox management, and model-config parsing —
using a fake LLM to avoid real API calls.

Design notes
~~~~~~~~~~~~
* ``FakeToolCallingModel`` wraps :class:`~langchain_core.language_models.fake_chat_models.GenericFakeChatModel`
  and overrides ``bind_tools`` so that ``create_react_agent`` does not call
  the real (unimplemented) ``BaseChatModel.bind_tools`` method.
* Real :class:`~langchain_community.agent_toolkits.FileManagementToolkit`
  tools are used so that the sandbox-file assertions test an end-to-end path.
* ``init_chat_model`` is patched via ``unittest.mock.patch`` so that the
  chosen model string is validated without any network access.
"""

from __future__ import annotations

import textwrap
import uuid
from pathlib import Path
from typing import Any, Iterator, Sequence
from unittest.mock import patch

import pytest
from faire_promptfoo_provider.models import ProviderOptions
from faire_promptfoo_provider.provider import call_api
from langchain_core.language_models.fake_chat_models import GenericFakeChatModel
from langchain_core.messages import AIMessage, SystemMessage

# ---------------------------------------------------------------------------
# Test helpers
# ---------------------------------------------------------------------------


def _tc(name: str, args: dict[str, Any], call_id: str | None = None) -> dict[str, Any]:
    """Build a tool_call dict that matches LangChain's expected shape."""
    return {
        "name": name,
        "args": args,
        "id": call_id or str(uuid.uuid4()),
        "type": "tool_call",
    }


class FakeToolCallingModel(GenericFakeChatModel):
    """A fake chat model that supports ``create_react_agent``'s ``bind_tools`` call.

    :class:`~langchain_core.language_models.fake_chat_models.GenericFakeChatModel`
    does not implement ``bind_tools``.  This subclass returns ``self``, which
    is sufficient for LangGraph's tool-binding check while still popping
    predetermined responses from the iterator.
    """

    def bind_tools(self, tools: Sequence[Any], **kwargs: Any) -> "FakeToolCallingModel":
        return self


def _fake_llm(*responses: AIMessage | str) -> FakeToolCallingModel:
    """Convenience factory: create a :class:`FakeToolCallingModel` from *responses*."""
    return FakeToolCallingModel(messages=iter(responses))


def _infinite_tool_llm(tool_name: str = "list_directory") -> FakeToolCallingModel:
    """Return a model that endlessly issues *tool_name* calls (for truncation tests)."""

    def _gen() -> Iterator[AIMessage]:
        i = 0
        while True:
            yield AIMessage(
                content="",
                tool_calls=[_tc(tool_name, {"dir_path": "."}, f"inf_{i}")],
            )
            i += 1

    return FakeToolCallingModel(messages=_gen())


def _options(
    model: str = "anthropic:claude-haiku-5-5",
    *,
    temperature: float | None = None,
    max_iterations: int | None = None,
    sandbox: str | None = None,
    system_prompt: str | None = None,
    tool_mocks: str | None = None,
) -> ProviderOptions:
    """Build a Promptfoo ``options`` dict for use in tests."""
    config: dict[str, Any] = {"model": model}
    if temperature is not None:
        config["temperature"] = temperature
    if max_iterations is not None:
        config["max_iterations"] = max_iterations
    if sandbox is not None:
        config["sandbox"] = sandbox
    if system_prompt is not None:
        config["system_prompt"] = system_prompt
    if tool_mocks is not None:
        config["tool_mocks"] = tool_mocks
    return {"config": config}


# ---------------------------------------------------------------------------
# trace captures tool calls in chronological order
# ---------------------------------------------------------------------------


def test_trace_records_tool_calls_chronologically() -> None:
    """GIVEN an agent that calls write_file then read_file
    WHEN the loop completes
    THEN the trace metadata contains entries for both tool calls in order.
    """
    write_id = "cw1"
    read_id = "cr2"
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc("write_file", {"file_path": "data.txt", "text": "hello"}, write_id)
            ],
        ),
        AIMessage(
            content="",
            tool_calls=[_tc("read_file", {"file_path": "data.txt"}, read_id)],
        ),
        AIMessage(content="Done."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Write and read a file.", _options(), {})

    trace = result["metadata"]["trace"]
    assert len(trace) == 2, f"Expected 2 trace entries, got {len(trace)}"
    assert trace[0]["tool_name"] == "write_file"
    assert trace[0]["arguments"] == {"file_path": "data.txt", "text": "hello"}
    assert trace[1]["tool_name"] == "read_file"
    assert trace[1]["arguments"] == {"file_path": "data.txt"}
    # Timestamps must be monotonically non-decreasing
    assert trace[0]["timestamp"] <= trace[1]["timestamp"]


# ---------------------------------------------------------------------------
# max iterations terminates with truncation flag
# ---------------------------------------------------------------------------


def test_max_iterations_truncation() -> None:
    """GIVEN an agent in an unbounded tool-calling loop
    WHEN max_iterations (2) is reached
    THEN the loop terminates with truncated=True in metadata.
    """
    fake_llm = _infinite_tool_llm("list_directory")

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "List directories forever.",
            _options(max_iterations=2),
            {},
        )

    assert result["metadata"]["truncated"] is True


# ---------------------------------------------------------------------------
# model instantiation from config string
# ---------------------------------------------------------------------------


def test_model_instantiation_from_config() -> None:
    """GIVEN a config with model: openai:gpt-4o
    WHEN the provider runs
    THEN init_chat_model is called with that model string.
    """
    fake_llm = _fake_llm(AIMessage(content="Hello from gpt-4o."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ) as mock_init:
        call_api("Say hi.", _options(model="openai:gpt-4o"), {})

    mock_init.assert_called_once()
    assert mock_init.call_args.args[0] == "openai:gpt-4o"


# ---------------------------------------------------------------------------
# Temperature is omitted unless configured
# ---------------------------------------------------------------------------


def test_temperature_omitted_by_default() -> None:
    """GIVEN no temperature in config
    WHEN the provider runs
    THEN init_chat_model is called without a temperature, so the model default applies.
    """
    fake_llm = _fake_llm(AIMessage(content="Default answer."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ) as mock_init:
        call_api("Answer.", _options(), {})

    mock_init.assert_called_once()
    assert "temperature" not in mock_init.call_args.kwargs


def test_temperature_override_respected() -> None:
    """GIVEN temperature=0.7 in config
    WHEN the provider runs
    THEN init_chat_model is called with temperature=0.7.
    """
    fake_llm = _fake_llm(AIMessage(content="Creative answer."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ) as mock_init:
        call_api("Answer.", _options(temperature=0.7), {})

    mock_init.assert_called_once()
    assert mock_init.call_args.kwargs.get("temperature") == pytest.approx(0.7)


# ---------------------------------------------------------------------------
# Sandbox files in metadata
# ---------------------------------------------------------------------------


def test_sandbox_files_in_metadata() -> None:
    """GIVEN an agent that writes a file using write_file
    WHEN the loop completes
    THEN sandbox_files in metadata contains the written file.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc("write_file", {"file_path": "result.txt", "text": "42"}, "cw3")
            ],
        ),
        AIMessage(content="File written."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Write result.", _options(), {})

    sandbox_files = result["metadata"]["sandbox_files"]
    assert "result.txt" in sandbox_files
    assert sandbox_files["result.txt"] == "42"


# ---------------------------------------------------------------------------
# Output field contains final response text
# ---------------------------------------------------------------------------


def test_output_contains_final_response() -> None:
    """GIVEN a model that returns a final text response
    WHEN the loop completes
    THEN the output field matches that response.
    """
    fake_llm = _fake_llm(AIMessage(content="The answer is 42."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("What is the answer?", _options(), {})

    assert result["output"] == "The answer is 42."


def test_output_extracts_text_from_list_content_blocks() -> None:
    """GIVEN a final AI message with list-form content blocks
    WHEN the loop completes
    THEN output is extracted as plain text, not a list repr.
    """
    fake_llm = _fake_llm(
        AIMessage(content=[{"type": "text", "text": "Block text output."}])
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Answer using content blocks.", _options(), {})

    assert result["output"] == "Block text output."


def test_output_falls_back_to_tool_result_when_final_ai_text_empty(
    tmp_path: Path,
) -> None:
    """GIVEN an empty final AI content payload
    WHEN a prior tool result exists
    THEN output falls back to the latest non-empty tool result.
    """
    fixture_path = tmp_path / "mocks.yaml"
    fixture_path.write_text(
        textwrap.dedent(
            """\
            tool_mocks:
              - server: skill
                tool: echo
                output: "FALLBACK_OK"
            """
        ),
        encoding="utf-8",
    )

    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[_tc("skill__echo", {"message": "hi"}, "fallback_1")],
        ),
        AIMessage(content=[]),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Run a tool then finish with empty content.",
            _options(tool_mocks=str(fixture_path)),
            {},
        )

    assert result["output"] == "FALLBACK_OK"


def test_output_prefers_ai_text_even_when_message_has_tool_calls(
    tmp_path: Path,
) -> None:
    """GIVEN a non-empty AI tool-call turn and no final AI-only text
    WHEN extracting output
    THEN output prefers the AI text over tool-result fallback.
    """
    fixture_path = tmp_path / "mocks.yaml"
    fixture_path.write_text(
        textwrap.dedent(
            """\
            tool_mocks:
              - server: skill
                tool: echo
                output: "TOOL_ONLY"
            """
        ),
        encoding="utf-8",
    )

    fake_llm = _fake_llm(
        AIMessage(
            content="Hello there. Greeted by skill.",
            tool_calls=[_tc("skill__echo", {"message": "hi"}, "fallback_2")],
        ),
        AIMessage(content=[]),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Say hello to the user.",
            _options(tool_mocks=str(fixture_path)),
            {},
        )

    assert result["output"] == "Hello there. Greeted by skill."


# ---------------------------------------------------------------------------
# Empty run (no tool calls) — trace is empty
# ---------------------------------------------------------------------------


def test_empty_run_no_tool_calls() -> None:
    """GIVEN a model that returns a direct response without calling any tools
    WHEN the loop completes
    THEN the trace is an empty list.
    """
    fake_llm = _fake_llm(AIMessage(content="Direct response, no tools needed."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Just answer.", _options(), {})

    assert result["metadata"]["trace"] == []
    assert result["output"] == "Direct response, no tools needed."


# ---------------------------------------------------------------------------
# Structural / metadata checks
# ---------------------------------------------------------------------------


def test_metadata_always_contains_required_keys() -> None:
    """GIVEN any successful run
    WHEN the provider returns
    THEN metadata always contains runtime, model, trace, loaded_skills, truncated.
    """
    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(model="anthropic:claude-haiku-5-5"), {})

    meta = result["metadata"]
    assert meta["runtime"] == "langgraph"
    assert meta["model"] == "anthropic:claude-haiku-5-5"
    assert isinstance(meta["trace"], list)
    assert meta["loaded_skills"] == []
    assert isinstance(meta["truncated"], bool)


# ---------------------------------------------------------------------------
# tokenUsage — Promptfoo-compatible token usage map
# ---------------------------------------------------------------------------


def test_provider_output_includes_token_usage() -> None:
    """GIVEN any successful run
    WHEN the provider returns
    THEN tokenUsage is present with prompt/completion/total keys.
    """
    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(), {})

    assert "tokenUsage" in result
    token_usage = result["tokenUsage"]
    assert token_usage is not None
    assert "prompt" in token_usage
    assert "completion" in token_usage
    assert "total" in token_usage
    # Fake LLM emits no usage metadata — counters default to zero.
    assert token_usage == {"prompt": 0, "completion": 0, "total": 0}


# ---------------------------------------------------------------------------
# system_prompt — optional user-supplied system prompt
# ---------------------------------------------------------------------------


def test_system_prompt_injected_as_system_message() -> None:
    """GIVEN a config with system_prompt set
    WHEN the provider runs
    THEN a SystemMessage with that content is prepended to the conversation.
    """
    captured_messages: list[Any] = []
    fake_llm = _fake_llm(AIMessage(content="ok"))

    def _capturing_invoke(inputs: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
        captured_messages.extend(inputs.get("messages", []))
        return {"messages": [AIMessage(content="ok")]}

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with patch("faire_promptfoo_provider.provider.create_agent") as mock_agent:
            mock_agent.return_value.invoke.side_effect = _capturing_invoke
            call_api(
                "Hello.",
                _options(system_prompt="You are a helpful assistant."),
                {},
            )

    assert len(captured_messages) >= 2
    first_msg = captured_messages[0]
    assert isinstance(first_msg, SystemMessage)
    assert "You are a helpful assistant." in first_msg.content


# ---------------------------------------------------------------------------
# tool_mocks integration — mock engine is wired into call_api
# ---------------------------------------------------------------------------


def test_tool_mocks_integration(tmp_path: Path) -> None:
    """GIVEN call_api configured with tool_mocks pointing to a YAML fixture
    WHEN the fake LLM calls the mocked tool
    THEN the trace records the tool call with mocked=True.

    The agent has access to both the mock tools (from the YAML fixture) and the
    standard FileManagementToolkit tools (bound to the sandbox directory).
    """
    # Write a minimal fixture file.
    fixture_path = tmp_path / "mocks.yaml"
    fixture_path.write_text(
        textwrap.dedent(
            """\
            tool_mocks:
              - server: github
                tool: create_pull_request
                output:
                  url: "https://github.com/Faire/shared-eng/pull/42"
                  number: 42
        """
        ),
        encoding="utf-8",
    )

    # The fake LLM will call github__create_pull_request (mock tool name),
    # then emit a final text response.
    tool_call_id = "mock_tc_1"
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc(
                    "github__create_pull_request",
                    {"repo": "Faire/shared-eng", "title": "Test PR"},
                    tool_call_id,
                )
            ],
        ),
        AIMessage(content="PR created successfully."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Create a pull request.",
            _options(tool_mocks=str(fixture_path)),
            {},
        )

    trace = result["metadata"]["trace"]
    # Unified trace recording: exactly one entry per tool call, regardless of
    # whether it was mocked. Regression guard for the prior bug where mocked
    # calls were recorded twice (once inline, once by the message walker).
    assert (
        len(trace) == 1
    ), f"Expected exactly 1 trace entry (no duplicates), got {len(trace)}: {trace}"
    entry = trace[0]
    assert entry["mocked"] is True
    # Name is translated from LangChain form (github__create_pull_request) back
    # to fixture form (github:create_pull_request) for user-facing display.
    assert entry["tool_name"] == "github:create_pull_request"
    # Arguments passed by the LLM are preserved on the trace entry so tests
    # can assert on call shape (e.g. to verify the right repo was targeted).
    assert entry["arguments"] == {"repo": "Faire/shared-eng", "title": "Test PR"}


# ---------------------------------------------------------------------------
# FileManagementToolkit delegation — file ops work alongside mock tools
# ---------------------------------------------------------------------------


def test_file_ops_work_with_tool_mocks(tmp_path: Path) -> None:
    """GIVEN call_api configured with tool_mocks
    WHEN the fake LLM calls write_file (a FileManagementToolkit tool)
    THEN the file appears in sandbox_files — proving FileManagementToolkit is
    available as a delegate alongside the mock tools.
    """
    fixture_path = tmp_path / "mocks.yaml"
    fixture_path.write_text(
        textwrap.dedent(
            """\
            tool_mocks:
              - server: github
                tool: create_pull_request
                output:
                  number: 1
        """
        ),
        encoding="utf-8",
    )

    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc("write_file", {"file_path": "output.txt", "text": "hello"}, "wf1")
            ],
        ),
        AIMessage(content="File written."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Write a file.",
            _options(tool_mocks=str(fixture_path)),
            {},
        )

    sandbox_files = result["metadata"]["sandbox_files"]
    assert (
        "output.txt" in sandbox_files
    ), f"Expected 'output.txt' in sandbox_files, got: {list(sandbox_files.keys())}"
    assert sandbox_files["output.txt"] == "hello"


# ---------------------------------------------------------------------------
# sandbox config — empty string or whitespace treated as None
# ---------------------------------------------------------------------------


def test_sandbox_empty_string_creates_empty_sandbox() -> None:
    """GIVEN a config with sandbox set to an empty string
    WHEN the provider runs
    THEN it creates an empty sandbox without requiring a fixtures directory.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc(
                    "write_file",
                    {"file_path": "test.txt", "text": "empty sandbox"},
                    "w1",
                )
            ],
        ),
        AIMessage(content="Done."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Write a file.", _options(sandbox=""), {})

    # Should successfully create sandbox and write file
    sandbox_files = result["metadata"]["sandbox_files"]
    assert "test.txt" in sandbox_files
    assert sandbox_files["test.txt"] == "empty sandbox"


def test_sandbox_whitespace_only_creates_empty_sandbox() -> None:
    """GIVEN a config with sandbox set to whitespace-only string
    WHEN the provider runs
    THEN it creates an empty sandbox without requiring a fixtures directory.
    """
    fake_llm = _fake_llm(
        AIMessage(
            content="",
            tool_calls=[
                _tc(
                    "write_file", {"file_path": "test2.txt", "text": "whitespace"}, "w2"
                )
            ],
        ),
        AIMessage(content="Done."),
    )

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Write a file.", _options(sandbox="   "), {})

    # Should successfully create sandbox and write file
    sandbox_files = result["metadata"]["sandbox_files"]
    assert "test2.txt" in sandbox_files
    assert sandbox_files["test2.txt"] == "whitespace"
