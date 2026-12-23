"""
Integration tests for skill loading via ``skills_ref``.

These tests exercise the end-to-end ``call_api`` stack for skill loading:

- A valid ``skills_ref`` path results in ``loaded_skills`` being populated
  in the output metadata.
- A ``skills_ref`` path that does not exist (or is not a valid skill
  directory) raises ``skills_ref.ParseError``.
- Multiple skill paths are loaded in the configured order and all appear
  in ``loaded_skills``.

Design notes
~~~~~~~~~~~~
* Skill directories are written to ``tmp_path`` (pytest fixture) so tests are
  fully isolated from the real filesystem.  Each directory contains a
  well-formed ``SKILL.md`` with the required frontmatter fields.
* ``init_chat_model`` is patched so no real LLM calls are made.
* The ``FakeToolCallingModel`` pattern is borrowed from ``test_provider.py``
  so that ``create_react_agent`` can bind tools without error.
"""

from __future__ import annotations

import uuid
from pathlib import Path
from typing import Any, Sequence
from unittest.mock import patch

import pytest
from faire_promptfoo_provider.provider import _copy_skills_to_sandbox, call_api
from langchain_core.language_models.fake_chat_models import GenericFakeChatModel
from langchain_core.messages import AIMessage, SystemMessage
from skills_ref import ParseError

# ---------------------------------------------------------------------------
# Test helpers (mirrors test_provider.py patterns)
# ---------------------------------------------------------------------------


def _tc(name: str, args: dict[str, Any], call_id: str | None = None) -> dict[str, Any]:
    """Build a tool_call dict matching LangChain's expected shape."""
    return {
        "name": name,
        "args": args,
        "id": call_id or str(uuid.uuid4()),
        "type": "tool_call",
    }


class FakeToolCallingModel(GenericFakeChatModel):
    """Fake chat model with ``bind_tools`` support for ``create_react_agent``."""

    def bind_tools(self, tools: Sequence[Any], **kwargs: Any) -> "FakeToolCallingModel":
        return self


def _fake_llm(*responses: AIMessage | str) -> FakeToolCallingModel:
    return FakeToolCallingModel(messages=iter(responses))


def _options(
    model: str = "anthropic:claude-3-haiku-20240307",
    *,
    skill_paths: str | list[str] | None = None,
) -> dict[str, Any]:
    """Build a Promptfoo ``options`` dict, optionally with ``skill_paths``."""
    config: dict[str, Any] = {"model": model}
    if skill_paths is not None:
        config["skill_paths"] = skill_paths
    return {"config": config}


def _write_skill_dir(
    parent: Path,
    name: str,
    description: str = "A test skill.",
) -> Path:
    """Create a valid skill directory with a properly-fronted SKILL.md.

    Args:
        parent:      Parent directory under which the skill directory is created.
        name:        Skill directory name; also used as the ``name`` frontmatter
                     field (should be kebab-case).
        description: Value for the ``description`` frontmatter field.

    Returns:
        Path to the newly created skill directory.
    """
    skill_dir = parent / name
    skill_dir.mkdir(parents=True, exist_ok=True)
    (skill_dir / "SKILL.md").write_text(
        f"---\nname: {name}\ndescription: {description}\n---\n\n# {name}\nContent.",
        encoding="utf-8",
    )
    return skill_dir


# ---------------------------------------------------------------------------
# loaded_skills metadata is populated
# ---------------------------------------------------------------------------


def test_single_skill_loaded_skills_metadata(tmp_path: Path) -> None:
    """GIVEN a test config with a valid skill directory
    WHEN the provider runs
    THEN loaded_skills metadata lists the skill path.
    """
    skill_dir = _write_skill_dir(tmp_path, "my-skill")

    fake_llm = _fake_llm(AIMessage(content="Done."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Do something.", _options(skill_paths=str(skill_dir)), {})

    assert result["metadata"]["loaded_skills"] == [str(skill_dir)]


def test_loaded_skills_metadata_is_list_of_strings(tmp_path: Path) -> None:
    """GIVEN a valid skills_ref config
    WHEN the provider runs
    THEN loaded_skills in metadata is a list of strings.
    """
    skill_dir = _write_skill_dir(tmp_path, "my-skill")

    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(skill_paths=str(skill_dir)), {})

    loaded = result["metadata"]["loaded_skills"]
    assert isinstance(loaded, list)
    assert all(isinstance(s, str) for s in loaded)
    assert len(loaded) == 1


# ---------------------------------------------------------------------------
# missing skill directory raises ParseError
# ---------------------------------------------------------------------------


def test_missing_skill_raises_parse_error(tmp_path: Path) -> None:
    """GIVEN a test config referencing a non-existent skill directory
    WHEN the provider runs
    THEN skills_ref.ParseError is raised.
    """
    nonexistent = str(tmp_path / "does_not_exist")

    fake_llm = _fake_llm(AIMessage(content="Done."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with pytest.raises(ParseError):
            call_api("Do something.", _options(skill_paths=nonexistent), {})


def test_skill_dir_missing_skill_md_raises_parse_error(tmp_path: Path) -> None:
    """GIVEN a directory that exists but contains no SKILL.md
    WHEN the provider runs
    THEN skills_ref.ParseError is raised referencing the directory.
    """
    empty_dir = tmp_path / "no-skill-here"
    empty_dir.mkdir()

    fake_llm = _fake_llm(AIMessage(content="Done."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with pytest.raises(ParseError):
            call_api("Do something.", _options(skill_paths=str(empty_dir)), {})


# ---------------------------------------------------------------------------
# multiple skills loaded in configured order
# ---------------------------------------------------------------------------


def test_multiple_skills_loaded_in_order(tmp_path: Path) -> None:
    """GIVEN a test config with multiple skill directories
    WHEN the provider runs
    THEN all skills are listed in loaded_skills in configured order.
    """
    skill_a = _write_skill_dir(tmp_path, "skill-a", "Skill A does A things.")
    skill_b = _write_skill_dir(tmp_path, "skill-b", "Skill B does B things.")

    fake_llm = _fake_llm(AIMessage(content="Done."))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api(
            "Do something.",
            _options(skill_paths=[str(skill_a), str(skill_b)]),
            {},
        )

    assert result["metadata"]["loaded_skills"] == [str(skill_a), str(skill_b)]


# ---------------------------------------------------------------------------
# Backward-compat baseline — no skills_ref
# ---------------------------------------------------------------------------


def test_no_skills_ref_returns_empty_loaded_skills() -> None:
    """GIVEN no skills_ref in config
    WHEN the provider runs
    THEN loaded_skills is an empty list (backward-compat baseline).
    """
    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(), {})

    assert result["metadata"]["loaded_skills"] == []


def test_no_skills_ref_defaults_to_parent_skill_dir_when_present(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """GIVEN no skills_ref and CWD under <skill>/tests
    WHEN the parent directory contains SKILL.md
    THEN the provider defaults skill_paths to ../ and loads that skill.
    """
    skill_root = _write_skill_dir(tmp_path, "my-skill", "Skill from parent.")
    test_dir = skill_root / "tests"
    test_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.chdir(test_dir)

    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(), {})

    assert result["metadata"]["loaded_skills"] == [".."]


def test_no_skills_ref_does_not_force_parent_when_missing_skill_md(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    """GIVEN no skills_ref and CWD under <something>/tests/<name>
    WHEN the parent directory has no SKILL.md
    THEN the provider keeps loaded_skills empty.
    """
    test_dir = tmp_path / "not-a-skill" / "tests" / "routing"
    test_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.chdir(test_dir)

    fake_llm = _fake_llm(AIMessage(content="ok"))

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        result = call_api("Go.", _options(), {})

    assert result["metadata"]["loaded_skills"] == []


# ---------------------------------------------------------------------------
# XML injection — skills XML is used as the system message
# ---------------------------------------------------------------------------


def test_skills_xml_injected_as_system_message(tmp_path: Path) -> None:
    """GIVEN a valid skills_ref config
    WHEN the provider runs
    THEN the XML from skills_ref.to_prompt is injected as a SystemMessage
    containing <available_skills> and the skill name.
    """
    skill_dir = _write_skill_dir(tmp_path, "my-skill", "Does something useful.")
    captured_messages: list[Any] = []

    fake_llm = _fake_llm(AIMessage(content="Done."))

    def _capturing_invoke(inputs: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
        captured_messages.extend(inputs.get("messages", []))
        return {"messages": [AIMessage(content="Done.")]}

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with patch(
            "faire_promptfoo_provider.provider.create_agent"
        ) as mock_create_agent:
            mock_create_agent.return_value.invoke.side_effect = _capturing_invoke
            call_api("Do something.", _options(skill_paths=str(skill_dir)), {})

    assert len(captured_messages) >= 2, "Expected at least SystemMessage + HumanMessage"
    first_msg = captured_messages[0]
    assert isinstance(
        first_msg, SystemMessage
    ), "First message should be a SystemMessage"
    assert "<available_skills>" in first_msg.content
    assert "my-skill" in first_msg.content


# ---------------------------------------------------------------------------
# _copy_skills_to_sandbox — unit tests
# ---------------------------------------------------------------------------


def test_copy_skills_to_sandbox_creates_skill_under_dot_skills(tmp_path: Path) -> None:
    """GIVEN a valid skill directory
    WHEN _copy_skills_to_sandbox is called
    THEN the skill is copied into <sandbox>/.skills/<name>/.
    """
    skill_dir = _write_skill_dir(tmp_path / "skills", "my-skill", "A test skill.")
    sandbox_dir = tmp_path / "sandbox"
    sandbox_dir.mkdir()

    result = _copy_skills_to_sandbox([skill_dir], str(sandbox_dir))

    assert len(result) == 1
    dest = result[0]
    assert dest == sandbox_dir / ".skills" / "my-skill"
    assert (dest / "SKILL.md").is_file()
    assert "my-skill" in (dest / "SKILL.md").read_text(encoding="utf-8")


def test_copy_skills_to_sandbox_excludes_tests_dir(tmp_path: Path) -> None:
    """GIVEN a skill directory containing a tests/ subdirectory
    WHEN _copy_skills_to_sandbox is called
    THEN the tests/ subdirectory is NOT copied.
    """
    skill_dir = _write_skill_dir(tmp_path / "skills", "my-skill")
    tests_dir = skill_dir / "tests"
    tests_dir.mkdir()
    (tests_dir / "test_example.py").write_text("assert True", encoding="utf-8")
    # Also add a non-test file to confirm it IS copied
    (skill_dir / "helpers.py").write_text("# helper", encoding="utf-8")

    sandbox_dir = tmp_path / "sandbox"
    sandbox_dir.mkdir()

    result = _copy_skills_to_sandbox([skill_dir], str(sandbox_dir))

    dest = result[0]
    assert (dest / "SKILL.md").is_file()
    assert (dest / "helpers.py").is_file()
    assert not (
        dest / "tests"
    ).exists(), "tests/ directory should be excluded from copy"


def test_copy_skills_to_sandbox_multiple_skills(tmp_path: Path) -> None:
    """GIVEN multiple skill directories
    WHEN _copy_skills_to_sandbox is called
    THEN each skill is copied into its own subdirectory under .skills/.
    """
    skills_root = tmp_path / "skills"
    skill_a = _write_skill_dir(skills_root, "skill-a", "Skill A.")
    skill_b = _write_skill_dir(skills_root, "skill-b", "Skill B.")

    sandbox_dir = tmp_path / "sandbox"
    sandbox_dir.mkdir()

    result = _copy_skills_to_sandbox([skill_a, skill_b], str(sandbox_dir))

    assert len(result) == 2
    assert result[0] == sandbox_dir / ".skills" / "skill-a"
    assert result[1] == sandbox_dir / ".skills" / "skill-b"
    assert (result[0] / "SKILL.md").is_file()
    assert (result[1] / "SKILL.md").is_file()


def test_copy_skills_to_sandbox_nonexistent_skill_raises(tmp_path: Path) -> None:
    """GIVEN a skill path that does not exist
    WHEN _copy_skills_to_sandbox is called
    THEN ParseError is raised from read_properties.
    """
    sandbox_dir = tmp_path / "sandbox"
    sandbox_dir.mkdir()
    nonexistent = tmp_path / "does-not-exist"

    with pytest.raises(ParseError):
        _copy_skills_to_sandbox([nonexistent], str(sandbox_dir))


def test_copy_skills_to_sandbox_empty_list(tmp_path: Path) -> None:
    """GIVEN no skill paths
    WHEN _copy_skills_to_sandbox is called
    THEN it returns an empty list and creates no .skills/ directory.
    """
    sandbox_dir = tmp_path / "sandbox"
    sandbox_dir.mkdir()

    result = _copy_skills_to_sandbox([], str(sandbox_dir))

    assert result == []
    assert not (sandbox_dir / ".skills").exists()


# ---------------------------------------------------------------------------
# Skills XML <location> points inside the sandbox
# ---------------------------------------------------------------------------


def test_skills_xml_location_points_inside_sandbox(tmp_path: Path) -> None:
    """GIVEN a valid skill directory
    WHEN the provider runs
    THEN the <location> in the system message XML points inside the sandbox
    (under .skills/) rather than the original skill path.
    """
    skill_dir = _write_skill_dir(tmp_path, "my-skill", "Does something useful.")
    captured_messages: list[Any] = []

    fake_llm = _fake_llm(AIMessage(content="Done."))

    def _capturing_invoke(inputs: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
        captured_messages.extend(inputs.get("messages", []))
        return {"messages": [AIMessage(content="Done.")]}

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with patch(
            "faire_promptfoo_provider.provider.create_agent"
        ) as mock_create_agent:
            mock_create_agent.return_value.invoke.side_effect = _capturing_invoke
            call_api("Do something.", _options(skill_paths=str(skill_dir)), {})

    first_msg = captured_messages[0]
    assert isinstance(first_msg, SystemMessage)
    # The location should point inside the sandbox (.skills/) not the original path
    assert ".skills/my-skill" in first_msg.content
    assert "<location>" in first_msg.content


# ---------------------------------------------------------------------------
# Updated skills preamble content
# ---------------------------------------------------------------------------


def test_skills_preamble_instructs_agent_to_read_location(tmp_path: Path) -> None:
    """GIVEN a valid skill directory
    WHEN the provider runs
    THEN the system message contains the updated preamble instructing the agent
    to read the skill file at the <location> path.
    """
    skill_dir = _write_skill_dir(tmp_path, "my-skill", "Does something useful.")
    captured_messages: list[Any] = []

    fake_llm = _fake_llm(AIMessage(content="Done."))

    def _capturing_invoke(inputs: dict[str, Any], **kwargs: Any) -> dict[str, Any]:
        captured_messages.extend(inputs.get("messages", []))
        return {"messages": [AIMessage(content="Done.")]}

    with patch(
        "faire_promptfoo_provider.provider.init_chat_model", return_value=fake_llm
    ):
        with patch(
            "faire_promptfoo_provider.provider.create_agent"
        ) as mock_create_agent:
            mock_create_agent.return_value.invoke.side_effect = _capturing_invoke
            call_api("Do something.", _options(skill_paths=str(skill_dir)), {})

    first_msg = captured_messages[0]
    assert isinstance(first_msg, SystemMessage)
    # The updated preamble must instruct the agent to read from the location path
    content_lower = first_msg.content.lower()
    assert (
        "read" in content_lower and "location" in content_lower
    ), "Preamble should instruct the agent to read from the skill's <location> path"
    assert (
        "not callable" in content_lower
    ), "Preamble should clarify that skills are not callable tools"
