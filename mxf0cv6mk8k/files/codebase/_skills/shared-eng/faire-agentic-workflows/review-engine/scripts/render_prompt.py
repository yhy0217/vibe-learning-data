#!/usr/bin/env python3
"""Render one model step's prompt from today's Faire Review profile.

The review engine sends today's prompts unchanged, so it renders them from
`pr-ops/code-review-orchestrator.yaml` at run time instead of keeping copies.
The Jinja setup mirrors faire-agent's `TemplateRenderer` (StrictUndefined,
`truthy`/`falsy` filters, boolean-like strings normalized), which cannot be
imported here, so byte parity with production is not guaranteed.

Usage:
    python3 render_prompt.py --operation perform_reviews --vars vars.json
    python3 render_prompt.py --system-prompt --vars vars.json

Prints the rendered prompt (or the profile's `defaults.system_prompt`) to
stdout. Exits 1 when the operation has no prompt or a variable the prompt
needs is missing.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

import yaml
from jinja2 import Environment, StrictUndefined, TemplateError

DEFAULT_PROFILE = (
    Path(__file__).resolve().parents[2] / "pr-ops" / "code-review-orchestrator.yaml"
)

_TRUE_STRINGS = ("true", "1", "yes")
_FALSE_STRINGS = ("false", "0", "no")


class RenderError(Exception):
    pass


def _truthy(value: Any) -> bool:
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        return value.strip().lower() in _TRUE_STRINGS
    return bool(value)


def _falsy(value: Any) -> bool:
    return not _truthy(value)


def _normalize_scalar(value: Any) -> Any:
    if isinstance(value, str):
        lower = value.strip().lower()
        if lower in _TRUE_STRINGS:
            return True
        if lower in _FALSE_STRINGS:
            return False
    return value


def _normalize(context: dict[str, Any]) -> dict[str, Any]:
    normalized: dict[str, Any] = {}
    for key, value in context.items():
        if isinstance(value, dict):
            normalized[key] = _normalize(value)
        elif isinstance(value, list):
            normalized[key] = [
                _normalize(item) if isinstance(item, dict) else _normalize_scalar(item)
                for item in value
            ]
        else:
            normalized[key] = _normalize_scalar(value)
    return normalized


def load_prompt(operation: str, profile: Path = DEFAULT_PROFILE) -> str:
    operations = yaml.safe_load(profile.read_text(encoding="utf-8"))["operations"]
    if operation not in operations:
        raise RenderError(f"operation {operation!r} not found in {profile}")
    prompt = operations[operation].get("prompt")
    if not isinstance(prompt, str):
        raise RenderError(f"operation {operation!r} has no prompt (not a model step)")
    return prompt


def load_system_prompt(profile: Path = DEFAULT_PROFILE) -> str:
    prompt = yaml.safe_load(profile.read_text(encoding="utf-8"))["defaults"].get(
        "system_prompt"
    )
    if not isinstance(prompt, str):
        raise RenderError(f"{profile} has no defaults.system_prompt")
    return prompt


def _render(template: str, variables: dict[str, Any], what: str) -> str:
    env = Environment(undefined=StrictUndefined)  # trunk-ignore(bandit/B701)
    env.filters["truthy"] = _truthy
    env.filters["falsy"] = _falsy
    try:
        return env.from_string(template).render(**_normalize(variables))
    except TemplateError as exc:
        raise RenderError(f"rendering {what} failed: {exc}") from exc


def render_prompt(
    operation: str, variables: dict[str, Any], profile: Path = DEFAULT_PROFILE
) -> str:
    return _render(load_prompt(operation, profile), variables, repr(operation))


def render_system_prompt(
    variables: dict[str, Any], profile: Path = DEFAULT_PROFILE
) -> str:
    return _render(load_system_prompt(profile), variables, "the system prompt")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    part = parser.add_mutually_exclusive_group(required=True)
    part.add_argument("--operation")
    part.add_argument("--system-prompt", action="store_true")
    parser.add_argument(
        "--vars", required=True, type=Path, help="JSON object of template variables"
    )
    parser.add_argument("--profile", type=Path, default=DEFAULT_PROFILE)
    args = parser.parse_args(argv)

    variables = json.loads(args.vars.read_text(encoding="utf-8"))
    if not isinstance(variables, dict):
        print("--vars must hold a JSON object", file=sys.stderr)
        return 1
    try:
        if args.system_prompt:
            sys.stdout.write(render_system_prompt(variables, args.profile))
        else:
            sys.stdout.write(render_prompt(args.operation, variables, args.profile))
    except RenderError as exc:
        print(str(exc), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
