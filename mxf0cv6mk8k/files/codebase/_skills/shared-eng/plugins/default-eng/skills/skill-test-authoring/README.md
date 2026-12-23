# skill-test-authoring

A guided workflow for creating `promptfooconfig.yaml` test configurations for
Faire AI skills using the [`faire-promptfoo-provider`](https://github.com/Faire/shared-eng/tree/main/skill-testing/faire-promptfoo-provider/)
Promptfoo provider.

---

## Quick Start

**Invoke the skill** in Claude Code by saying one of:

- `/skill-test-authoring`
- "test my skill at `skills/my-skill/`"
- "create a test config for my skill"
- "write a promptfooconfig.yaml for my skill"

The skill will read your `SKILL.md`, ask about your testing goals, and produce a
draft `promptfooconfig.yaml`. It will not run `promptfoo eval` — you must review
and approve the config first.

---

## Running tests

The only file you need to create is `promptfooconfig.yaml`. Run tests with:

```bash
faire agent skills test <skill-name>
```

The CLI handles Python environment setup, Anthropic API key provisioning, and
provider path rewriting automatically. No `provider.py`, `pyproject.toml`, or
`uv.lock` files need to be checked in.

---

## Enactment vs Intent

Choose the right test type for your goal:

|                      | **Enactment**                                            | **Intent**                                                  |
| -------------------- | -------------------------------------------------------- | ----------------------------------------------------------- |
| **What it tests**    | The skill runs end-to-end and produces correct output    | The skill loads and steers the agent to use the right tools |
| **Assertions check** | `sandbox_files`, `trace`, `subagents`, text output       | `tool_invocations`, `loaded_skills`, text output            |
| **Needs sandbox?**   | Yes — fixture files the agent can read/write             | No                                                          |
| **Speed**            | Slower (full agent loop + real tools)                    | Faster (no side effects)                                    |
| **When to use**      | New skills, file-producing skills, end-to-end confidence | Behavioural rules, tool-routing checks, offline CI          |

See the runnable examples:

- [`examples/hello-world/`](./examples/hello-world/) — file output + tool-use trace
- [`examples/skill-loading/`](./examples/skill-loading/) — skill loading + Python assertions

---

## Review Checklist

Before running `promptfoo eval`, verify every item:

- [ ] `id: python:../provider.py` is set and `provider.py` shim exists in the `tests/` directory
- [ ] `model` is correct for this test (default: `anthropic:claude-haiku-5-5`)
- [ ] `skill_paths` points at the skill directory you want to test
- [ ] `sandbox` path exists and contains the right fixture files (enactment tests only)
- [ ] `tool_mocks` path exists if offline mocking is configured
- [ ] Each test's `vars.task` / `vars.prompt` is a realistic user instruction
- [ ] Each assertion targets the right metadata field (`sandbox_files`, `trace`, `subagents`, `tool_invocations`, `loaded_skills`)
- [ ] Assertion `reason` strings clearly describe the failure
- [ ] No PII or secrets in fixture files or prompt variables
- [ ] YAML is valid — run `npx js-yaml promptfooconfig.yaml` to check

Then run:

```bash
cd <your-skill>/tests
uv run npx --yes promptfoo@latest eval -c <suite>/promptfooconfig.yaml --no-cache
```

---

## Common Assertion Patterns

### `contains` — substring match

```yaml
- type: contains
  value: "expected phrase"
```

Use for: confirming the agent mentioned a filename, action, or key phrase.

---

### `javascript` — inline metadata inspection

**Check a file was written:**

```yaml
- type: javascript
  description: output.txt was written to sandbox
  value: |
    const files = (context.providerResponse?.metadata || {}).sandbox_files || {};
    const ok = 'output.txt' in files;
    return { pass: ok, score: ok ? 1 : 0,
             reason: ok ? 'output.txt found' : 'output.txt missing' };
```

**Check a tool was called:**

```yaml
- type: javascript
  description: Agent called a write tool
  value: |
    const trace = (context.providerResponse?.metadata || {}).trace || [];
    const names = trace.map(t => t.tool_name);
    const ok = names.some(n => n.includes('write'));
    return { pass: ok, score: ok ? 1 : 0,
             reason: ok ? `write tool found: [${names}]` : `no write tool. Got: [${names}]` };
```

**Check the skill was loaded:**

```yaml
- type: javascript
  description: Skill context was injected
  value: |
    const loaded = (context.providerResponse?.metadata || {}).loaded_skills || [];
    return { pass: loaded.length > 0, score: loaded.length > 0 ? 1 : 0,
             reason: loaded.length > 0 ? `loaded: [${loaded}]` : 'loaded_skills is empty' };
```

**Available metadata fields:**

| Field                  | Type                                                               | Description                               |
| ---------------------- | ------------------------------------------------------------------ | ----------------------------------------- |
| `sandbox_files`        | `{ path: content }`                                                | Files written to sandbox (text only)      |
| `sandbox_binary_files` | `string[]`                                                         | Paths of binary files in sandbox          |
| `trace`                | `{ tool_name, arguments, result, timestamp, mocked }[]`            | All tool calls in order                   |
| `tool_invocations`     | `{ name, args }[]`                                                 | Simplified alias of trace                 |
| `messages`             | `{ role, content, tool_calls?, tool_call_id? }[]`                  | Full conversation history                 |
| `loaded_skills`        | `string[]`                                                         | Skill paths loaded into the agent context |
| `subagents`            | `{ prompt, output, traces, tool_calls, skill_calls, subagents }[]` | Recorded delegated subagent runs          |
| `truncated`            | `boolean`                                                          | `true` if agent hit `max_iterations`      |
| `model`                | `string`                                                           | Resolved model string used                |
| `runtime`              | `string`                                                           | Always `"langgraph"`                      |

---

### `python` — external assertion script

Create `assert_my_check.py` next to your config:

**Simple style** (pytest-like — raise `AssertionError` on failure):

```python
from typing import Any

def get_assert(output: str, context: dict[str, Any]) -> bool:
    metadata = context["providerResponse"]["metadata"]
    invocations = metadata.get("tool_invocations", [])
    assert invocations, "No tools were called"
    names = [t["name"] for t in invocations]
    assert any("write" in n for n in names), f"Expected write tool, got: {names}"
    return True
```

**Verbose style** (returns `GradingResult` dict with numeric score):

```python
from typing import Any

def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context["providerResponse"]["metadata"]
    invocations = metadata.get("tool_invocations", [])
    names = [t["name"] for t in invocations]
    passed = any("write" in n for n in names)
    return {
        "pass": passed,
        "score": 1.0 if passed else 0.0,
        "reason": f"write found in {names}" if passed else f"no write tool, got {names}",
    }
```

Reference in your config:

```yaml
- type: python
  description: Tool use is correct
  value: file://assert_my_check.py
```

---

### `llm-rubric` — LLM-as-judge

```yaml
- type: llm-rubric
  value: "The response is concise, professional, and correctly reports the result"
```

Use for subjective quality checks (tone, completeness) where deterministic
assertions are impractical. Slower and non-deterministic — use sparingly.

---

### Subagent workflow checks

If a skill delegates work via the `subagent` tool, add assertions for both
delegation and outcomes:

- Delegation evidence: `metadata.subagents.length`, child `prompt` markers,
  child `output` markers, parent `trace` includes `tool_name === "subagent"`.
- Outcome evidence: expected files/content in `sandbox_files` and final parent
  response.

Use [`examples/subagent-pipeline`](./examples/subagent-pipeline/) as the
reference pattern.

---

## Troubleshooting

**`ModuleNotFoundError: No module named 'faire_promptfoo_provider'`**
Re-run via the CLI — `faire agent skills test <skill-name>` — which manages
the Python environment automatically. If it persists, run `DEFAULT_ENV=staging faire auth`
to refresh your credentials.

**`sandbox_files` is empty after an enactment test**

- Confirm `sandbox: ./fixtures` is set in the provider config.
- Check the `trace` to see what the agent actually did — it may have failed to
  write the file, or written it to a different path.

**`loaded_skills` is empty**

- Confirm `skill_paths` is set and points at a directory containing a `SKILL.md`.
- The path is resolved relative to `promptfooconfig.yaml`.

**Agent hits `max_iterations` (`truncated: true`)**

- Increase `max_iterations` (default: 20) in the provider config.
- Simplify the task prompt — the agent may be stuck in a loop.

**Mocked tools (`tool_mocks`) not being used**

- Check `tool_mocks` is set to the correct path.
- Verify the mock YAML uses the exact `server` + `tool` names the agent calls.
  Inspect `metadata.trace` on a non-mocked run to find the correct names.

---

## Examples

Runnable examples live in [`./examples/`](./examples/). Each is a self-contained
Promptfoo config with its own `provider.py`, fixtures, and assertions.

| Example                                                  | Description                                                                                                                               |
| -------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| [`hello-world`](./examples/hello-world/)                 | Agent reads a file and writes a summary. Demonstrates sandbox file assertions and tool-use trace inspection.                              |
| [`llm-judge`](./examples/llm-judge/)                     | Uses a separate LLM to score agent output quality against a structured rubric with per-dimension diagnostics.                             |
| [`mock-engine`](./examples/mock-engine/)                 | Replaces live MCP tool calls with pre-recorded responses from `mocks.yaml`. Enables fully offline, deterministic tests.                   |
| [`python-assertion`](./examples/python-assertion/)       | Uses `type: python` assertion scripts (`get_assert`) to validate provider metadata — `tool_invocations`, `messages`, and `sandbox_files`. |
| [`skill-loading`](./examples/skill-loading/)             | Loads a `SKILL.md` via `skill_paths` and verifies it influences the agent's system prompt and output.                                     |
| [`subagent-pipeline`](./examples/subagent-pipeline/)     | Tests a two-stage subagent pipeline with assertions over `metadata.subagents` plus execution order checks via the tool trace.             |
| [`weighted-assertions`](./examples/weighted-assertions/) | Demonstrates weighted assertion scoring with custom Python checks for content quality and formatting.                                     |

---

## Further Reading

- Provider source: [`skill-testing/faire-promptfoo-provider/src/faire_promptfoo_provider/`](https://github.com/Faire/shared-eng/tree/main/skill-testing/faire-promptfoo-provider/src/faire_promptfoo_provider/)
- Promptfoo docs: [Promptfoo configuration guide](https://promptfoo.dev/docs/configuration/guide)
