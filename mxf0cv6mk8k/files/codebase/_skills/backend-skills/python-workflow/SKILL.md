---
name: python-workflow
description: Use when writing, editing, reviewing, or validating Python code, Python CLIs, Python scripts, pytest tests, or Python project configuration. Covers uv-managed environments, typed interfaces, boundary validation, test placement, and validation commands.
metadata:
  id: bf2c57f3-6a92-492d-b1b7-cca90c555b03
  version: 1
  product_area: DEVELOPER_EXPERIENCE
file_review_triggers:
  - "**/*.py"
  - "**/pyproject.toml"
  - "**/uv.lock"
---

## Environment and dependency workflow

Prefer `uv` for Python environments and command execution. Do not rely on global
Python packages, and do not introduce ad hoc `pip install` instructions.

Use the narrowest existing project workflow:

- If the project already has `pyproject.toml` or `uv.lock`, use `uv sync` to install
  dependencies and `uv run ...` for commands.
- For one-off or small local tooling, use `uv run ...` instead of creating a manual
  `python3 -m venv` workflow.
- If a persistent virtual environment is needed, prefer `uv venv` over
  `python3 -m venv`.
- Use `uv add` / `uv remove` for dependency changes when the project owns dependencies
  through `uv` metadata.

Respect repo-specific wrappers when they exist. If the repo exposes standard build,
lint, test, or dependency tools, use those instead of bypassing them with raw Python
commands.

## Code shape

- Keep Python code typed: add type hints on new or changed functions and keep public
  interfaces explicit.
- Validate external inputs at boundaries, such as CLI args, config files, environment
  variables, API payloads, and untrusted JSON.
- Prefer thin CLI adapters. Parse arguments and handle process exit near the entrypoint,
  then move logic into testable functions or modules.
- Avoid hiding business logic in scripts that can only be exercised through subprocesses.
- Keep temporary, single-use scripts in the repo's scratchpad location when the repo has
  one; otherwise avoid adding mergeable scripts unless they have lasting value.

## Tests and validation

- For behavior changes, add or update `pytest` coverage.
- Use focused tests first, then broader validation as needed.
- Prefer co-located Python tests named `foo_bar_test.py` unless the project already has
  a stronger convention.
- When running Python tests directly, prefer `uv run pytest ...` so the command uses the
  project environment.
- Run the repo's standard formatting, linting, and checks before claiming completion. In
  this backend repo, that usually means the standard lint/test tooling; use `./trunk fmt`
  and `./trunk check` only when that is the repo workflow you are intentionally invoking.

## Review checks

When reviewing Python changes, verify:

1. The change uses `uv` or an existing repo wrapper instead of global Python packages.
2. New or changed functions have explicit type hints.
3. External inputs are validated before business logic.
4. CLI code is thin and delegates to testable functions.
5. Behavior changes have focused pytest coverage.
6. Validation commands use the project environment rather than ambient machine state.
