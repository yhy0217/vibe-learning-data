# Adding Tests — Assertion Patterns Reference

This reference covers the four assertion types supported by `faire-promptfoo-provider`
and all available provider metadata fields. Read this after the scaffold in
`SKILL.md` is confirmed working and you're ready to add meaningful assertions.

---

## Assertion Types

### `contains` — substring match

The simplest assertion: checks whether a string appears in the agent's final
text output.

```yaml
- type: contains
  value: "summary.txt"
```

**Use when:** verifying the agent confirmed an action, mentioned a filename, or
reported a key phrase. Not useful for checking _quality_ or _correctness_ of
output.

---

### `javascript` — inline metadata inspection

Runs a JS snippet that receives `context.providerResponse.metadata` and returns
a `GradingResult` object.

**Check a file was written to sandbox:**

```yaml
- type: javascript
  description: output.txt was written to sandbox
  value: |
    const files = (context.providerResponse?.metadata || {}).sandbox_files || {};
    const ok = 'output.txt' in files;
    return {
      pass: ok,
      score: ok ? 1 : 0,
      reason: ok ? 'output.txt found in sandbox_files' : 'output.txt missing',
    };
```

**Check a specific tool was called:**

```yaml
- type: javascript
  description: Agent called a write tool
  value: |
    const trace = (context.providerResponse?.metadata || {}).trace || [];
    const names = trace.map(t => t.tool_name);
    const ok = names.some(n => n.includes('write'));
    return {
      pass: ok,
      score: ok ? 1 : 0,
      reason: ok
        ? `write tool found: [${names.join(', ')}]`
        : `no write tool. Got: [${names.join(', ')}]`,
    };
```

**Check the skill was loaded:**

```yaml
- type: javascript
  description: Skill context was injected
  value: |
    const loaded = (context.providerResponse?.metadata || {}).loaded_skills || [];
    return {
      pass: loaded.length > 0,
      score: loaded.length > 0 ? 1 : 0,
      reason: loaded.length > 0
        ? `loaded_skills: [${loaded.join(', ')}]`
        : 'loaded_skills is empty — check skill_paths in provider config',
    };
```

**Check a specific MCP tool was invoked via a mock fixture:**

The agent also has access to real file tools (`read_file`, `write_file`, etc.)
during a test run — those appear in the trace with `mocked: false`. MCP tools
served from `tool_mocks` appear with `mocked: true`. Filtering on both
`tool_name` and `mocked === true` confirms the agent called the right MCP tool
and that it was served from the fixture as expected.

```yaml
- type: javascript
  description: Agent invoked the mocked <server>:<tool>
  value: |
    const trace = (context.providerResponse?.metadata || {}).trace || [];
    const mocked = trace.filter(t =>
      t.tool_name === '<server>:<tool>' && t.mocked === true,
    );
    return {
      pass: mocked.length > 0,
      score: mocked.length > 0 ? 1 : 0,
      reason: mocked.length > 0
        ? `<tool> invoked ${mocked.length} time(s) via mock`
        : `<tool> NOT invoked. Tools used: [${trace.map(t => t.tool_name).join(', ')}]`,
    };
```

**Pair the trace check with a distinctive-fixture content assertion:**

Checking the tool was called proves _delegation_ — but the agent could still
hallucinate its final answer. Use distinctive fixture values that would
never plausibly appear by chance (unusual numbers like `424242`, made-up
tokens) and assert they appear in the response:

```yaml
- type: javascript
  description: Response contains distinctive values from the mock fixture
  value: |
    const response = String(output ?? '');
    const ok = /424[,]?242/.test(response);
    return {
      pass: ok,
      score: ok ? 1 : 0,
      reason: ok ? 'fixture value found in response' : 'fixture value missing',
    };
```

**Check subagent delegation metadata:**

```yaml
- type: javascript
  description: Exactly two subagent runs were recorded
  value: |
    const subagents = (context.providerResponse?.metadata || {}).subagents || [];
    const ok = subagents.length === 2 &&
      subagents.every(s => typeof s.prompt === 'string' && typeof s.output === 'string');
    return {
      pass: ok,
      score: ok ? 1 : 0,
      reason: ok
        ? 'Subagent metadata shape and count are valid'
        : `Unexpected subagents payload: ${JSON.stringify(subagents)}`,
    };
```

---

### `python` — external assertion script

References a `.py` file in the same directory that exports
`get_assert(output, context)`. More powerful than inline JS for multi-step
validation or numeric scoring.

```yaml
- type: python
  description: Tool use and output are both correct
  value: file://assert_my_check.py
```

**Simple style** — raise `AssertionError` on failure (like pytest):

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

**Verbose style** — return a `GradingResult` dict with numeric score:

```python
from typing import Any


def get_assert(output: str, context: dict[str, Any]) -> dict[str, Any]:
    metadata = context["providerResponse"]["metadata"]
    invocations = metadata.get("tool_invocations", [])
    names = [t["name"] for t in invocations]

    checks_passed = 0
    failures: list[str] = []

    if invocations:
        checks_passed += 1
    else:
        failures.append("No tools were called")

    if any("write" in n for n in names):
        checks_passed += 1
    else:
        failures.append(f"write tool not called; got: {names}")

    total = 2
    return {
        "pass": checks_passed == total,
        "score": checks_passed / total,
        "reason": "All checks passed" if not failures else "; ".join(failures),
    }
```

**When to use verbose style:** when you want partial credit (score between 0
and 1) or need to report multiple independent failure reasons.

---

### `llm-rubric` — LLM-as-judge

Asks a separate LLM to evaluate the agent's output against a natural-language
criterion.

```yaml
- type: llm-rubric
  value: "The response is professional, concise, and correctly reports the result"
```

**Use sparingly.** Slower (extra LLM call) and non-deterministic. Best for
subjective quality checks (tone, completeness, reasoning quality) where
deterministic assertions are impractical.

The rubric may only require what the test's prompt gives the agent. A rubric
that expects a specific fix or fact the prompt never states fails correct
answers at random; name the outcome the prompt supports (for example "routes
the merge through the queue, such as `/trunk merge`") instead.

---

## Available Metadata Fields

All fields are accessed via `context["providerResponse"]["metadata"]` in Python
or `context.providerResponse?.metadata` in JavaScript.

| Field                  | Type                                                               | Description                                                   |
| ---------------------- | ------------------------------------------------------------------ | ------------------------------------------------------------- |
| `sandbox_files`        | `{ "path": "content" }`                                            | UTF-8 text files written to sandbox after agent execution     |
| `sandbox_binary_files` | `string[]`                                                         | Paths of binary files in sandbox (content not captured)       |
| `trace`                | `{ tool_name, arguments, result, timestamp, mocked }[]`            | All tool calls in chronological order                         |
| `tool_invocations`     | `{ name, args }[]`                                                 | Simplified alias of trace (no result/timestamp/mocked fields) |
| `messages`             | `{ role, content, tool_calls?, tool_call_id? }[]`                  | Full serialized conversation history                          |
| `loaded_skills`        | `string[]`                                                         | Paths of skill documents injected into the system prompt      |
| `subagents`            | `{ prompt, output, traces, tool_calls, skill_calls, subagents }[]` | Delegated child runs, including recursive subagent trees      |
| `truncated`            | `boolean`                                                          | `true` if the agent hit `max_iterations` without finishing    |
| `model`                | `string`                                                           | Resolved LangChain model string used for the run              |
| `runtime`              | `string`                                                           | Always `"langgraph"`                                          |

### `trace` entry fields

Each entry in `trace` has:

```json
{
  "tool_name": "write_file",
  "arguments": { "file_path": "output.txt", "text": "Hello" },
  "result": "File written successfully",
  "timestamp": 1741700000.123,
  "mocked": false
}
```

### `messages` entry fields

Each entry in `messages` has:

```json
{
  "role": "ai",
  "content": "I'll write the file now.",
  "tool_calls": [
    {
      "name": "write_file",
      "args": { "file_path": "output.txt", "text": "Hello" }
    }
  ]
}
```

`tool_calls` is present only on `"ai"` messages. `tool_call_id` is present only
on `"tool"` result messages.

---

## Writing Good Assertions

A good assertion is **discriminating**: it passes when the skill genuinely
succeeds and fails when it doesn't.

**Prefer checking content over existence:**

```yaml
# Weak — passes even if the file is empty
- type: javascript
  value: |
    const files = (context.providerResponse?.metadata || {}).sandbox_files || {};
    return { pass: 'output.txt' in files, ... };

# Stronger — also checks the content
- type: javascript
  value: |
    const files = (context.providerResponse?.metadata || {}).sandbox_files || {};
    const content = files['output.txt'] || '';
    const ok = content.includes('expected phrase');
    return { pass: ok, score: ok ? 1 : 0,
             reason: ok ? 'Content correct' : `Content missing. Got: ${content.slice(0, 100)}` };
```

**Check what matters, not what's trivially true:**

- `contains: "I"` — too weak, always passes
- `contains: "summary.txt"` — useful if the agent should confirm the filename
- `javascript` checking `sandbox_files['summary.txt']` content — stronger

**Use `trace` to verify process, `sandbox_files` to verify outcomes:**

- Process assertion: "Agent called read_file before write_file" (trace order)
- Outcome assertion: "summary.txt was written with non-empty content" (sandbox_files)

Both together give you confidence the skill works correctly.

For delegated skills, pair process/outcome checks with `subagents` checks:

- Process: parent `trace` includes `subagent` tool calls in expected order.
- Delegation: `subagents` entries include expected child prompts/outputs.
- Outcome: final files/response still match contract.
