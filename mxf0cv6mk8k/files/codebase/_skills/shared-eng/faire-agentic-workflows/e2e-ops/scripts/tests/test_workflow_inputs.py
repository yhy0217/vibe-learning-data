"""Tests for scripts/workflow_inputs.py."""

from __future__ import annotations

import importlib.util
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "workflow_inputs.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("workflow_inputs", SCRIPT)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_normalize_optional_treats_placeholder_strings_as_empty() -> None:
    module = _load_module()

    assert module.normalize_optional(None) == ""
    assert module.normalize_optional("") == ""
    assert module.normalize_optional("  ") == ""
    assert module.normalize_optional("None") == ""
    assert module.normalize_optional("null") == ""
    assert module.normalize_optional("NONE") == ""
    assert module.normalize_optional(" backend ") == "backend"


def test_normalize_artifacts_path_defaults_to_tmp() -> None:
    module = _load_module()

    assert module.normalize_artifacts_path(None) == "./tmp"
    assert module.normalize_artifacts_path("") == "./tmp"
    assert module.normalize_artifacts_path("None") == "./tmp"
    assert module.normalize_artifacts_path("/var/artifacts") == "/var/artifacts"


def test_non_interactive_env_turns_off_git_and_gh_prompts() -> None:
    module = _load_module()

    assert module.NON_INTERACTIVE_ENV["GIT_TERMINAL_PROMPT"] == "0"
    assert module.NON_INTERACTIVE_ENV["GH_PROMPT_DISABLED"] == "1"


def test_resolve_run_id_uses_the_first_run_id_the_host_provides() -> None:
    module = _load_module()

    assert (
        module.resolve_run_id({"OZ_RUN_ID": "oz-1", "CURSOR_CONVERSATION_ID": "bc-2"})
        == "oz-1"
    )
    assert module.resolve_run_id({"RUN_ID": "run-0", "OZ_RUN_ID": "oz-1"}) == "run-0"
    assert module.resolve_run_id({"CURSOR_CONVERSATION_ID": "bc-2"}) == "bc-2"
    assert module.resolve_run_id({"SAMURAI_REQUEST_TOKEN": "token-3"}) == "token-3"
    assert module.resolve_run_id({"RUN_ID": "None", "OZ_RUN_ID": " oz-1 "}) == "oz-1"


def test_resolve_run_id_generates_a_uuid_when_the_host_provides_none() -> None:
    module = _load_module()

    first = module.resolve_run_id({})
    assert len(first) == 36
    assert first != module.resolve_run_id({})
