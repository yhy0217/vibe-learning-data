# faire-promptfoo-provider

A custom [Promptfoo](https://promptfoo.dev) provider that runs Faire AI skills through
a LangGraph agent loop for enactment testing.

## Overview

`faire-promptfoo-provider` is the execution engine for skill testing at Faire. It exposes a
`call_api(prompt, options, context)` function that Promptfoo invokes when evaluating
prompts against the `python:faire_promptfoo_provider.provider` provider.

## Installation

```bash
pip install -e .
```

To install with a specific model backend:

```bash
pip install -e ".[anthropic]"
pip install -e ".[openai]"
```

## Usage in Promptfoo

Reference this provider in your `promptfooconfig.yaml`:

```yaml
providers:
  - id: python:faire_promptfoo_provider.provider
    config:
      model: anthropic:claude-haiku-5-5
      sandbox: ./fixtures/my-sandbox # optional: filesystem fixture directory
      skills_ref: ./SKILL.md # optional: skill reference to load
```

## Configuration

| Key          | Type     | Default                      | Description                                       |
| ------------ | -------- | ---------------------------- | ------------------------------------------------- |
| `model`      | `string` | `anthropic:claude-haiku-5-5` | LangChain `init_chat_model` provider/model string |
| `sandbox`    | `string` | `null`                       | Path to a filesystem fixture directory (optional) |
| `skills_ref` | `string` | `null`                       | Path to skill reference file(s) (optional)        |

## Development

```bash
pip install -e ".[anthropic,openai]"
pytest
```

## CI note

Changes under `skill-testing/faire-promptfoo-provider/**` trigger the
`test-faire-promptfoo-provider` workflow on pull requests.

## Scope

This package provides the Promptfoo provider interface and scaffolding for
enactment testing: the LangGraph agent loop, sandbox management, skill loading
via `skills_ref`, and mock engine for deterministic offline testing.
