# Example: LLM-as-Judge Assertion

This example shows how to use a **separate LLM as a judge** to evaluate agent
output quality against a structured rubric.

## Why not use promptfoo's built-in `llm-rubric`?

Promptfoo ships `llm-rubric`, `model-graded-closedqa`, `factuality`, and other
built-in model-graded assertions. These work well when you're judging the
agent's **raw text output**. Use the built-in assertions when that's the case —
they're simpler and require no Python.

This custom judge pattern exists for cases the built-in assertions can't handle:

### 1. Agent output lives in `metadata.sandbox_files`, not `output`

`faire_promptfoo_provider` stores the agent's meaningful artefacts (files it
wrote) in `metadata.sandbox_files`. The raw `output` string is often just an
acknowledgement like _"Done, I've saved explanation.txt."_ Promptfoo's built-in
assertions only see `output` — they have no access to
`context.providerResponse.metadata`. Only `type: python` assertions receive the
full `context` dict, so a Python judge is the only way to evaluate the actual
file content.

### 2. Multi-dimension structured scoring

`llm-rubric` returns a simple pass/fail with a reason string. This judge
returns per-dimension scores (clarity, accuracy, completeness) with individual
reasoning, making it easy to diagnose _which_ dimension caused a failure — not
just that something failed.

### 3. Externalized rubric

The rubric lives in `rubric.md` — a separate Markdown file that non-engineers
can review and edit without touching Python. Built-in `llm-rubric` embeds the
rubric as an inline YAML string.

## When to use this pattern

| Scenario                                           | Use                   |
| -------------------------------------------------- | --------------------- |
| Judging the agent's text reply                     | Built-in `llm-rubric` |
| Judging files the agent wrote to sandbox           | **This pattern**      |
| Need per-dimension scores for diagnostics          | **This pattern**      |
| Need a rubric non-engineers can edit independently | **This pattern**      |
| Simple pass/fail quality gate                      | Built-in `llm-rubric` |

## How it works

```text
Agent writes explanation.txt to sandbox
        │
        ▼
judge.py reads explanation.txt from metadata.sandbox_files
        │
        ▼
LangChain sends content + rubric.md to judge model
        │
        ▼
Judge returns structured JSON with per-dimension scores
        │
        ▼
get_assert() normalises score to 0.0–1.0, applies threshold
```

The judge uses [LangChain's `init_chat_model`][init-chat-model] so it is not
coupled to any specific provider. Change `_JUDGE_MODEL` in `judge.py` to switch
(e.g. `openai:gpt-4o-mini`) — just install the corresponding `langchain-*`
package.

[init-chat-model]: https://python.langchain.com/docs/how_to/chat_models_universal_init/

## Rubric

The rubric lives in `rubric.md` so non-engineers can adjust scoring criteria
without touching Python. It defines three dimensions:

| Dimension    | What is measured                                         |
| ------------ | -------------------------------------------------------- |
| Clarity      | Logical flow, sentence structure, appropriate vocabulary |
| Accuracy     | Technical correctness                                    |
| Completeness | Core concept coverage within the given length            |

Each dimension is scored 1–5. `overall_score = round(mean(clarity, accuracy,
completeness))`. A test passes when `overall_score >= 3`.

## Running

```bash
cd skills/skill-test-authoring/examples
uv sync
export ANTHROPIC_API_KEY=...
cd llm-judge
PROMPTFOO_PYTHON=$(uv run which python) npx --yes promptfoo@latest eval
```

The examples `pyproject.toml` already includes `faire-promptfoo-provider[anthropic]`,
which pulls in `langchain-anthropic`. To use a different judge provider, add the
corresponding extra to the examples `pyproject.toml` (e.g. `faire-promptfoo-provider[openai]`)
and change `_JUDGE_MODEL` in `judge.py`.

## Files

| File                   | Purpose                                                                      |
| ---------------------- | ---------------------------------------------------------------------------- |
| `promptfooconfig.yaml` | Two test cases with structural + judge assertions                            |
| `provider.py`          | Shim re-exporting `call_api` from the installed package                      |
| `judge.py`             | Python assertion — calls judge model via LangChain, parses structured scores |
| `rubric.md`            | Scoring rubric (clarity, accuracy, completeness on 1–5 scale)                |

## Where the judge reads the content

`judge.py` prefers the persisted file over the raw agent output string:

```python
explanation = next(
    (v for k, v in sandbox_files.items() if k.endswith("explanation.txt")),
    "",
)
content_to_judge = explanation or output
```

This ensures you evaluate what the agent actually _wrote_, not what it _said_ it
wrote. If the agent writes inline (no file), the raw `output` string is used as
a fallback.

## Adapting for your skill

1. Update `rubric.md` with dimensions and scoring criteria relevant to your
   skill's output.
2. In `judge.py`, change the file name in the `sandbox_files` lookup to match
   your skill's output file (instead of `explanation.txt`).
3. Adjust `_PASS_THRESHOLD` and `_JUDGE_MODEL` as needed.
4. Update the structural assertion in `promptfooconfig.yaml` to check for your
   skill's expected output file.
5. Tune `weight` values to reflect how important structural validity vs. quality
   is for your use-case.

## Metadata returned by the provider

Assertion scripts access output files via
`context.providerResponse.metadata.sandbox_files`:

| Key               | Description                                    |
| ----------------- | ---------------------------------------------- |
| `explanation.txt` | The technical explanation written by the agent |

Use `.endswith("explanation.txt")` when iterating `sandbox_files` keys so
assertions are agnostic to nesting depth — the same convention as the
[subagent-pipeline example][subagent].

[subagent]: ../subagent-pipeline/README.md
