"""Smoke tests for the address-github-comments agent profile.

Validates the YAML shape and key contract invariants — notably that comment_id
is an optional input (not required) and that the gather_comments prompt threads
it through so the agent can enter targeted single-comment mode.
"""

from __future__ import annotations

from pathlib import Path

import yaml

_PROFILE_PATH = Path(__file__).parents[4] / "pr-ops" / "address-github-comments.yaml"


def _load_profile() -> dict:
    return yaml.safe_load(_PROFILE_PATH.read_text())


def _load_operations() -> dict:
    return _load_profile()["operations"]


def test_profile_yaml_parses() -> None:
    profile = _load_profile()
    assert profile["agent_name"] == "address_github_comments"
    assert "pr_link" in profile["input_schema"]["required"]


def test_comment_id_is_optional_input() -> None:
    profile = _load_profile()
    props = profile["input_schema"]["properties"]
    assert (
        "comment_id" in props
    ), "comment_id must be declared in input_schema.properties"
    assert (
        "comment_id" not in profile["input_schema"]["required"]
    ), "comment_id must not be in required — it is an optional targeted-mode flag"


def test_comment_id_type_is_string() -> None:
    profile = _load_profile()
    assert profile["input_schema"]["properties"]["comment_id"]["type"] == "string"


def test_gather_comments_prompt_references_comment_id() -> None:
    ops = _load_operations()
    prompt = ops["gather_comments"]["prompt"]
    assert (
        "comment_id" in prompt
    ), "gather_comments prompt must thread comment_id through to the agent"


def test_gather_comments_depends_on_nothing() -> None:
    ops = _load_operations()
    assert "depends_on" not in ops["gather_comments"]


def test_address_comment_depends_on_gather_comments() -> None:
    ops = _load_operations()
    assert "gather_comments" in ops["address_comment"]["depends_on"]


def test_generate_commit_summary_depends_on_address_comment() -> None:
    ops = _load_operations()
    assert "address_comment" in ops["generate_commit_summary"]["depends_on"]


def test_resolve_addressed_comments_gated_on_resolve_flag() -> None:
    ops = _load_operations()
    when = ops["resolve_addressed_comments"]["when"]
    assert "resolve" in when


def test_defaults_enabled_mcps_include_address_comments_tools() -> None:
    profile = _load_profile()
    enabled_mcps = profile["defaults"]["enabled_mcps"]
    assert "address-comments:list_unresolved_comments" in enabled_mcps
    assert "address-comments:start_comment_work" in enabled_mcps
    assert "address-comments:resolve_comment" in enabled_mcps


def test_gather_comments_enabled_mcps_include_list_unresolved_comments() -> None:
    ops = _load_operations()
    enabled_mcps = ops["gather_comments"]["enabled_mcps"]
    assert "address-comments:list_unresolved_comments" in enabled_mcps
    assert "github-remote:fetch_github_pull_request_comments" in enabled_mcps


def test_address_comment_enabled_mcps_include_start_comment_work_only() -> None:
    ops = _load_operations()
    enabled_mcps = ops["address_comment"]["enabled_mcps"]
    assert "address-comments:start_comment_work" in enabled_mcps
    assert "address-comments:resolve_comment" not in enabled_mcps, (
        "address_comment must not call resolve_comment — that only happens "
        "after push, in resolve_addressed_comments"
    )


def test_resolve_addressed_comments_enabled_mcps_include_resolve_comment() -> None:
    ops = _load_operations()
    enabled_mcps = ops["resolve_addressed_comments"]["enabled_mcps"]
    assert "address-comments:resolve_comment" in enabled_mcps


def test_address_comment_prompt_references_mcp_tools() -> None:
    ops = _load_operations()
    prompt = ops["address_comment"]["prompt"]
    assert "start_comment_work" in prompt
    assert "Do NOT call" in prompt and "resolve_comment" in prompt, (
        "address_comment prompt must explicitly instruct against calling "
        "resolve_comment (deferred until after push)"
    )


def test_gather_comments_prompt_references_list_unresolved_comments() -> None:
    ops = _load_operations()
    prompt = ops["gather_comments"]["prompt"]
    assert "list_unresolved_comments" in prompt


def test_resolve_addressed_comments_prompt_leaves_resolve_and_reply_unset() -> None:
    ops = _load_operations()
    prompt = ops["resolve_addressed_comments"]["prompt"]
    assert "unset" in prompt.lower(), (
        "resolve_addressed_comments must instruct leaving resolve/reply unset "
        "so resolve_comment falls back to the PR author's autopilot settings"
    )
    assert "resolve: true" not in prompt
    assert "reply: false" not in prompt
