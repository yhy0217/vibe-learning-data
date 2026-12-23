# Examples

This directory contains runnable Promptfoo examples that demonstrate the different
testing patterns supported by `faire-promptfoo-provider`.

The examples directory is its own [uv](https://docs.astral.sh/uv/) project. It
installs `faire-promptfoo-provider` as a dependency so each example can use
`provider.py` without any extra setup.

---

## Prerequisites

- Node.js ≥ 18 (for `npx promptfoo`)
- Python ≥ 3.11 and [uv](https://docs.astral.sh/uv/)
- `ANTHROPIC_API_KEY` set in your environment

---

## Setup

Install the Python dependencies once from this directory:

```bash
cd examples/
uv sync
```

---

## Available examples

| Example                                       | Description                                                                                                                               |
| --------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| [`hello-world`](hello-world/)                 | Agent reads a file and writes a summary. Demonstrates sandbox file assertions and tool-use trace inspection.                              |
| [`llm-judge`](llm-judge/)                     | Uses a separate LLM (via LangChain) to score agent output quality against a structured rubric with per-dimension diagnostics.             |
| [`mock-engine`](mock-engine/)                 | Replaces live MCP tool calls with pre-recorded responses from `mocks.yaml`. Enables fully offline, deterministic tests.                   |
| [`python-assertion`](python-assertion/)       | Uses `type: python` assertion scripts (`get_assert`) to validate provider metadata — `tool_invocations`, `messages`, and `sandbox_files`. |
| [`skill-loading`](skill-loading/)             | Loads a `SKILL.md` via `skill_paths` and verifies it influences the agent's system prompt and output.                                     |
| [`subagent-pipeline`](subagent-pipeline/)     | Tests a two-stage subagent pipeline with custom assertions for structure and execution order via the tool trace.                          |
| [`weighted-assertions`](weighted-assertions/) | Demonstrates weighted assertion scoring with custom Python checks for content quality and formatting.                                     |

---

## How to run a specific example

```bash
cd examples/hello-world
PROMPTFOO_PYTHON=$(uv run which python) npx --yes promptfoo@latest eval
```

> **Tip:** Promptfoo caches LLM responses by default. Leave caching enabled to save
> time and money on repeat runs. Only pass `--no-cache` when you explicitly need a
> fresh result.

Substitute any example name from the table above. Because `uv` traverses parent
directories to locate `pyproject.toml`, running `uv run which python` from any
example subdirectory resolves to this project's virtual environment automatically.

---

## Creating your own test

Use the [`hello-world/`](hello-world/) example as a minimal starting point.
The parent skill's [`SKILL.md`](../SKILL.md) contains inline enactment and
intent scaffolds you can copy-paste into a new `promptfooconfig.yaml`.
