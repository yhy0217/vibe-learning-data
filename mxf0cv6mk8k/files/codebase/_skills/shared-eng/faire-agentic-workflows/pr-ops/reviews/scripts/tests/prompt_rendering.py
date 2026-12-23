"""Render orchestrator operation prompts with Jinja for mode-gated tests."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import yaml
from jinja2 import Environment

_PROFILE_PATH = Path(__file__).parents[3] / "code-review-orchestrator.yaml"

_DEFAULT_SKILL: dict[str, Any] = {
    "path": ".claude/skills/example/SKILL.md",
    "id": "example",
    "triggered_by": ["test"],
    "review_model": None,
}

_DEFAULT_FINDING: dict[str, Any] = {
    "file_path": "src/example.py",
    "line_start": 10,
    "line_end": 12,
    "confidence": 0.8,
    "severity": 0.5,
    "description": "Example finding",
    "idx": 0,
}


def _load_operation_prompt(operation_name: str) -> str:
    operations = yaml.safe_load(_PROFILE_PATH.read_text())["operations"]
    prompt = operations[operation_name]["prompt"]
    if not isinstance(prompt, str):
        raise TypeError(f"{operation_name}.prompt must be a string")
    return prompt


def render_operation_prompt(
    operation_name: str,
    *,
    mode: str,
    repo: str = "backend",
    skill: dict[str, Any] | None = None,
    finding: dict[str, Any] | None = None,
    fetch_pr_metadata: dict[str, Any] | None = None,
    pr_number: int | None = None,
) -> str:
    """Render an operation prompt with the same variables the runner supplies."""
    env = Environment()
    template = env.from_string(_load_operation_prompt(operation_name))
    context: dict[str, Any] = {
        "mode": mode,
        "repo": repo,
        "resolve_target_id": {"target_id": "pr_1"},
        "skill": skill if skill is not None else _DEFAULT_SKILL,
        "finding": finding if finding is not None else _DEFAULT_FINDING,
    }
    if fetch_pr_metadata is not None:
        context["fetch_pr_metadata"] = fetch_pr_metadata
    if pr_number is not None:
        context["pr_number"] = pr_number
    return template.render(**context)
