---
name: skill-test-authoring
description: >
  Guided workflow for authoring promptfooconfig.yaml test configurations for
  Faire AI skills using the faire-promptfoo-provider provider. Use this skill
  whenever someone wants to test a skill, write a test config, create a
  promptfooconfig.yaml, set up skill evals, or says "test my skill", "create
  a test config", "write tests for my skill", "add promptfoo tests", or
  "how do I test my skill". Always trigger this skill when promptfoo or
  skill testing is mentioned, even if the user doesn't say "test config"
  explicitly.
disable-model-invocation: true
metadata:
  id: 345ae57e-7bdd-4e13-a05d-60fdcb42ed65
  version: 5
  product_area: AI_TOOLS
  default_install: true
  stability: experimental
user-invocable: true
---

# Skill Test Authoring

A guided workflow for creating `promptfooconfig.yaml` test configurations that
validate Faire AI skills using the `faire-promptfoo-provider` Promptfoo provider.

> **Important:** This skill produces a draft config for human review. It does
> **not** execute `promptfoo eval` automatically. You must review and approve
> the config before running it.

**Two-phase workflow:**

1. **Setup** (this file) — scaffold the test directory with a working config
2. **Adding tests** — expand with meaningful assertions; read
   [`references/adding-tests.md`](references/adding-tests.md) when ready

---

## Step 1 — Gather Inputs

Before writing any config, collect two things:

**1a. The skill path.**
Ask the user for the path to the skill they want to test (e.g.
`skills/my-skill/`). Then read `<skill-path>/SKILL.md` to understand:

- What the skill does (the `description` field)
- What tools or MCPs it uses
- What outputs or side effects it produces

**1b. Testing goals.**
Ask the user which type of tests they need (or both):

| Goal                                                         | Test type     | When to use                                                           |
| ------------------------------------------------------------ | ------------- | --------------------------------------------------------------------- |
| Verify the skill _runs correctly end-to-end_                 | **Enactment** | The skill writes files, calls tools, produces observable side effects |
| Verify the skill _uses the right tools_ without running them | **Intent**    | You want to validate tool-call patterns without live execution        |

If unsure, default to **enactment** for new skills and add intent tests later.

**1c. MCP tools and mocking.**

Skills identify MCPs by a server name and tool name — e.g. the `github`
MCP's `create_pull_request` tool, or the `claude_ai_Snowflake_Internal`
MCP's `snowflake_query` tool. Specific SKILL.md files may refer to them
explicitly in whatever form the authoring runtime uses (Claude Code, for
example, exposes them as `mcp__<server>__<tool>` literals) or informally
("use the Snowflake MCP", "create a PR via the GitHub MCP"). What matters
for mocking is the server + tool pair.

Real MCP servers are not available in the test environment. When a skill's
test path exercises a tool that has no `tool_mocks` fixture, the agent either
hits the "tool not listed" branch or hangs waiting for an unreachable service.
Skills that gate MCP calls behind "if available" checks tolerate the missing
tool — those branches can stay unmocked. Anything the test path actually
exercises needs a fixture.

Each fixture is identified by `server` (the MCP server name, e.g. `github`
or `claude_ai_Snowflake_Internal`) and `tool` (the tool name, e.g.
`create_pull_request` or `snowflake_query`), plus a plausible output. The
fixture's shape matters; its exact values don't — the test is about the
agent's behaviour with the output, not the output itself. Step 3 uses these
to build `mocks.yaml`.

Skills that reference no MCPs don't need `tool_mocks`.

**CLI commands can't be mocked.** If a skill runs shell commands (e.g.
`faire ...`, `gh ...`, `git ...`) via a terminal tool, those execute for
real — there's no fixture mechanism for them. For skills that shell out,
either write the test task so it doesn't reach the CLI step, or accept
that path can't be covered by promptfoo tests and validate it manually.

---

## Step 2 — Determine Test Type

### Enactment tests

The agent runs in a sandboxed filesystem with real (or mocked) tools. Assertions
inspect:

- `metadata.sandbox_files` — files written during execution
- `metadata.trace` — ordered list of tool calls with results
- `metadata.subagents` — delegated runs with child prompt/output/trace context
- The agent's text output

Use enactment when you need end-to-end confidence that the skill actually does
what it claims.

### Intent tests

The agent runs with `skill_paths` set so the skill is loaded into context.
Assertions inspect:

- `metadata.tool_invocations` — which tools were called and with what args
- `metadata.loaded_skills` — confirms skill context was injected
- The agent's text output

Use intent tests when you want fast, deterministic checks that the skill
influences tool-use behaviour, without executing side effects.

---

## Step 3 — Create the Test Scaffold

Create a test directory for the skill (e.g. `skills/my-skill/tests/<suite>/`).

**The only file you need to create is `promptfooconfig.yaml`.** The
`faire agent skills test` CLI (local) and the `run-promptfoo` GitHub Action
(CI) manage the Python environment and provider shim automatically.

### `promptfooconfig.yaml` (scaffold)

Start from the [`hello-world`](examples/hello-world/) example
and fill in the required fields. A minimal scaffold looks like:

> **Critical — provider `id` field:** The provider `id` MUST use a relative
> `python:` path pointing to where `provider.py` would conventionally live
> (e.g. `python:faire_provider.py` from a `tests/intent/` directory).

**Enactment scaffold:**

```yaml
description: my-skill — <brief description of what this suite covers>

providers:
  # REQUIRED: id must be python:../provider.py — never "faire-promptfoo-provider" or a module path
  - id: python:../provider.py
    config:
      model: anthropic:claude-haiku-5-5
      skill_paths: ../../skills/my-skill/ # path to skill under test
      sandbox: ./fixtures # optional: create this dir with any seed files

prompts:
  - "{{task}}"

tests:
  - description: Agent completes the primary task
    vars:
      task: <natural-language instruction>
    assert:
      - type: contains
        value: <expected phrase in output>
```

If the skill calls MCPs (Step 1c identified MCP tools), add `tool_mocks:
./mocks.yaml` to the provider config and a trace assertion per tool:

```yaml
providers:
  - id: python:../provider.py
    config:
      # ... existing enactment config ...
      tool_mocks: ./mocks.yaml

tests:
  - assert:
      - type: javascript
        description: Agent invoked the mocked <server>:<tool>
        value: |
          const trace = (context.providerResponse?.metadata || {}).trace || [];
          const mocked = trace.filter(t =>
            t.tool_name === '<server>:<tool>' && t.mocked === true,
          );
          return { pass: mocked.length > 0, score: mocked.length > 0 ? 1 : 0 };
```

**Intent scaffold:**

```yaml
description: my-skill — intent tests verifying skill triggering

providers:
  # REQUIRED: id must be python:../provider.py — never "faire-promptfoo-provider" or a module path
  - id: python:../provider.py
    config:
      model: anthropic:claude-haiku-5-5
      skill_paths: ../../skills/my-skill/

prompts:
  - "{{prompt}}"

tests:
  - description: Skill context is loaded
    vars:
      prompt: <instruction that should trigger the skill>
    assert:
      - type: javascript
        description: metadata.loaded_skills is populated
        value: |
          const loaded = (context.providerResponse?.metadata || {}).loaded_skills || [];
          return { pass: loaded.length > 0, score: loaded.length > 0 ? 1 : 0,
                   reason: loaded.length > 0 ? `loaded: [${loaded}]` : 'loaded_skills is empty' };
```

`mocks.yaml` (in the same directory as `promptfooconfig.yaml`):

```yaml
tool_mocks:
  - server: <server>
    tool: <tool>
    output: <shape matching what the real MCP returns>
```

What's worth asserting on:

1. **The right MCP tools were called** — the trace assertion above covers
   this. Once the tool was called via the mock, the agent mechanically
   received the output; you don't need a separate "did the agent see the
   data" check.
2. **The agent acted correctly on the returned data** — skill-specific.
   The useful assertion here is a structural check on the agent's response
   for the action that _should_ follow from the mocked data (e.g., if the
   mock returned `status: approved`, the response mentions approval; if it
   returned a row count, the response summarizes that many rows). Avoid
   `llm-rubric` for this — subjective grading is flaky and tends to be the
   root cause of unstable skill tests.

See [`examples/mock-engine/`](examples/mock-engine/) for a runnable version.

See also the other runnable examples:

- [`examples/hello-world/`](examples/hello-world/) — minimal enactment test
- [`examples/skill-loading/`](examples/skill-loading/) — intent test with skill_paths
- [`examples/mock-engine/`](examples/mock-engine/) — MCP mocking with `tool_mocks`
- [`examples/subagent-pipeline/`](examples/subagent-pipeline/) — delegated subagent workflow checks

---

## Step 4 — Setup Review Gate

**STOP. Before adding more tests, confirm the scaffold runs end-to-end.**

Present the generated scaffold to the user and check:

```text
Setup checklist:

[ ] model and skill_paths are correct
[ ] sandbox directory exists (enactment tests only)
[ ] At least one test case with a realistic task prompt
[ ] YAML is valid — run: npx js-yaml promptfooconfig.yaml

Ready to verify the scaffold runs:
  faire agent skills test <skill-name>

  # To disable response caching (always hits the model):
  faire agent skills test <skill-name> --no-cache

  # To run a specific suite (default is "intent"):
  faire agent skills test <skill-name> --suite enactment
```

The `faire agent skills test` command handles Python environment setup, API
key provisioning, and provider path rewriting automatically. No separate
`uv sync` or environment configuration is needed.

Only proceed to execution after the user confirms the checklist. The skill must
not call `promptfoo eval` on behalf of the user.

---

## Step 5 — Adding Tests

Once the scaffold is confirmed working, expand it with meaningful assertions.

### Required: INPUT/EXPECT comment block per test

Every test case **must** have an INPUT/EXPECT comment block immediately above
it. This is the primary way engineers understand what a test is checking without
having to parse YAML or JavaScript assertions. Keep it up to date whenever
assertions change.

```yaml
tests:
  # ── Test 1: <short name> ───────────────────────────────────────────────────
  #
  # INPUT:  One sentence describing what the agent is asked to do.
  #
  # EXPECT: • First expected behavior
  #         • Second expected behavior
  #         • Third expected behavior
  # ──────────────────────────────────────────────────────────────────────────
  - description: <test description>
    vars:
      task: ...
    assert: ...
```

**Rules:**

- The `INPUT` line describes the prompt in plain English (not the full task text)
- Each `EXPECT` bullet maps to one or more assertions below — if you add or
  remove an assertion, update the bullet
- If an assertion becomes stale (e.g. a checked string changes), update both
  the assertion AND the matching EXPECT bullet together

Read [`references/adding-tests.md`](references/adding-tests.md) for:

- All four assertion types (`contains`, `javascript`, `python`, `llm-rubric`)
  with full code examples
- All available `metadata` fields (`sandbox_files`, `trace`,
  `tool_invocations`, `loaded_skills`, `messages`, `subagents`, `truncated`)
- Python assertion script patterns (simple bool style + verbose GradingResult)
- Guidance on writing discriminating assertions that catch real failures

### Subagent-specific assertion guidance

When a skill intentionally delegates work to child runs, assertions should
validate both delegation and outcomes:

- Verify `metadata.subagents` contains the expected number of child entries.
- Verify each entry has expected `prompt` and `output` markers.
- Verify parent `metadata.trace` includes `subagent` tool invocations.
- Keep standard outcome checks (`sandbox_files`, final output), so delegation
  evidence alone does not count as success.

For recursive workflows, also assert nested structure in
`metadata.subagents[i].subagents`.
