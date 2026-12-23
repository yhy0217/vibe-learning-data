#!/usr/bin/env python3
"""
Agent Profile Reviewer

Runs an LLM against a Faire Agent Profile (or agent package member) and outputs
formatted markdown suitable for a PR comment. Called by validate-faire-agents.yml
and validate-agent-package.yml for each changed agent.
Never fails — exits 0 always.

Requires ANTHROPIC_API_KEY. Exits 0 silently if the key is absent.

Mirrors the skill-testing reviewer pattern (skill-testing/review.py). The LLM
call and markdown formatting are shared via verifier_common.reviewer.

Cost: ~$0.01-0.03 per agent (Sonnet)
"""

import os
import sys
from pathlib import Path
from typing import Optional, Tuple

import jinja2
import yaml

# Make the repo-root `verifier_common` package importable (mirrors verifiers/_common.py).
_REPO_ROOT = Path(__file__).resolve().parent.parent
if str(_REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(_REPO_ROOT))

from verifier_common.reviewer import (  # noqa: E402
    ANTHROPIC_AVAILABLE,
    call_llm,
    format_as_markdown,
)


def _load_prompt() -> str:
    prompt_path = Path(__file__).parent / "prompts" / "reviewer.md"
    if prompt_path.exists():
        return prompt_path.read_text()
    raise FileNotFoundError(f"Reviewer prompt not found at {prompt_path}")


def _load_agent_yaml(
    agent_path: Path,
) -> Tuple[Optional[str], Optional[str], Optional[str]]:
    """
    Load and serialize agent YAML for the reviewer prompt.

    Returns:
        Tuple of (agent_name, agent_yaml_str, error_message)
    """
    if not agent_path.exists():
        return None, None, f"Agent file not found: {agent_path}"

    try:
        raw = agent_path.read_text()
        agent = yaml.safe_load(raw)
    except yaml.YAMLError as e:
        return None, None, f"Invalid YAML: {e}"
    except OSError as e:
        return None, None, f"Could not read agent file: {e}"

    if agent is None:
        return None, None, "Empty agent file"

    agent_name = (
        agent.get("name", agent_path.stem)
        if isinstance(agent, dict)
        else agent_path.stem
    )
    return agent_name, raw, None


def _build_prompt(
    agent_path: Path, agent_diff: str = ""
) -> Tuple[Optional[str], Optional[str]]:
    """
    Build the reviewer prompt for an agent profile.

    ``agent_diff`` is the unified diff of this agent file in the PR (empty when
    unavailable). When provided, the prompt directs the reviewer to focus on
    whether the changes introduce problems, instead of re-reviewing the whole
    profile from scratch — which is what let a subtle regression slip through a
    large, otherwise-solid profile.

    Returns:
        (prompt, error_message) — error_message is None on success
    """
    agent_name, agent_yaml, error = _load_agent_yaml(agent_path)
    if error:
        return None, f"Could not load agent: {error}"

    try:
        env = jinja2.Environment(  # nosec B701 - plain-text LLM prompt, not HTML
            undefined=jinja2.StrictUndefined,
            keep_trailing_newline=True,
        )
        prompt = env.from_string(_load_prompt()).render(
            agent_name=agent_name,
            agent_file=agent_path.name,
            agent_yaml=agent_yaml,
            agent_diff=agent_diff or "",
        )
        return prompt, None
    except FileNotFoundError as e:
        return None, f"Reviewer prompt file not found: {e}"
    except jinja2.UndefinedError as e:
        return None, f"Missing template variable in prompt: {e}"
    except Exception as e:
        return None, f"Could not render prompt ({type(e).__name__}): {e}"


def review(agent_path: Path, agent_diff: str = "") -> Optional[str]:
    """
    Run the LLM reviewer on an agent profile and return formatted markdown feedback.

    ``agent_diff`` is the unified diff for this agent in the PR (optional). When
    supplied, the reviewer prioritizes the changed lines.

    Returns None if the API key is missing, an error occurs, or there are no
    significant issues. Always returns without raising.
    """
    api_key = os.environ.get("ANTHROPIC_API_KEY")
    if not api_key or not ANTHROPIC_AVAILABLE:
        return None

    prompt, error = _build_prompt(agent_path, agent_diff)
    if error:
        print(f"[review.py] {agent_path.name}: {error}", file=sys.stderr)
        return None

    result, error = call_llm(prompt, api_key)
    if error or not result:
        print(
            f"[review.py] {agent_path.name}: {error or 'empty LLM result'}",
            file=sys.stderr,
        )
        return None

    return format_as_markdown(result, default_file=agent_path.name)


def _read_diff_file(diff_file: Optional[str]) -> str:
    """Read the unified diff from ``--diff-file`` (empty string when unusable)."""
    if not diff_file:
        return ""
    try:
        return Path(diff_file).read_text()
    except OSError as e:
        print(
            f"[review.py] could not read --diff-file {diff_file}: {e}", file=sys.stderr
        )
        return ""


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(
        description="Advisory LLM reviewer for a Faire Agent Profile."
    )
    parser.add_argument("agent_paths", nargs="+", help="Agent profile YAML file(s)")
    parser.add_argument(
        "--diff-file",
        default=None,
        help=(
            "Path to a file containing the unified diff for the agent in this PR. "
            "When given, the reviewer focuses on whether the change introduces "
            "problems. Applies to every agent_path passed in this invocation "
            "(the workflow calls review.py once per changed agent)."
        ),
    )
    args = parser.parse_args()

    diff_text = _read_diff_file(args.diff_file)

    for arg in args.agent_paths:
        path = Path(arg)
        if path.is_file():
            feedback = review(path, diff_text)
            if feedback:
                print(feedback)
