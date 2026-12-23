# Agent-Profile Authoring Guide (for plan execution)

The feature set you need to turn a plan into a high-quality faire-agent profile.
This is a working reference focused on **code-generation workflows**. For the
canonical, broader guide see the `ai-create-agent` skill; for the authoritative
field list see the agent-profiles JSON schema
(`faire-agent/schema/agent-profiles.schema.json` in the shared-eng repo).

---

## Profile skeleton

```yaml
name: <human-readable name> # required
agent_name: <snake_or_kebab_id> # optional, machine id
description: <what it does, when to use># required
author: <you>@faire.com # recommended
tags: [code-gen, <area>] # optional

input_schema: # optional but recommended
  type: object
  properties:
    feature: { type: string, description: "What to build" }
    dry_run: { type: boolean, default: false }
  required: [feature]

defaults: # required
  system_prompt: <role + global rules — keep SMALL>
  model: sonnet
  permission_mode: acceptEdits # `plan` breaks read-only MCP calls; see below
  parallel: true # run independent ops concurrently
  enabled_mcps: # allow-list: list EVERYTHING needed
    - github-remote:fetch_github_pull_request

operations: # required (v2 dict style)
  <operation_id>:
    description: <what this step does>
    prompt: <Jinja-templated instruction>
    depends_on: [<other_op>]
    when: <jinja condition>
    model: <override>
    permission_mode: <override>
    enabled_mcps: [<subset>]
    outputs:
      <field>: { type: string, description: <...> }
```

Required top-level keys: `name`, `description`, `operations`, `defaults`.

---

## Operations and the DAG

Operations are a **directed acyclic graph**, not a flat list. Author them so the
graph mirrors the plan.

- **`depends_on: [op_a, op_b]`** — wait for both. `op_a?` (trailing `?`) means
  "continue even if `op_a` was skipped or failed".
- **`parallel: true`** (in `defaults`) — independent operations run concurrently
  when their dependencies are satisfied. `parallel: false` is sequential with an
  implicit dependency on the previous op.
- **`when: <condition>`** — declarative gate; the engine skips the op if false.
  Base it on prior outputs or inputs, e.g.
  `when: discover.count|int > 0` or `when: not dry_run`.
  Do **not** write "PREREQUISITE: only run if…" inside the prompt — use `when`.

### Loops

```yaml
implement_each:
  for:
    var: file
    items: discover.target_files # an expression yielding a list
  prompt: Implement changes in {{ file }} (iteration {{ loop_index }})
  max_parallel: 3
```

Loop results: `{{ op.iterations }}`, `{{ op.successful }}`, `{{ op.failed }}`.

---

## What each operation sees at runtime

faire-agent runs each operation as its own Claude session. When an operation
executes, its agent receives only:

- the rendered **system prompt** (`defaults.system_prompt`);
- the rendered **operation `prompt`** — with every `{{ }}` already substituted
  (inputs, built-ins, and upstream `outputs`);
- the **MCP tools** you allowed for that op (`enabled_mcps`);
- its **permission mode**; and
- the **working directory** — the files on disk, shared by every operation.

It does **not** automatically inherit the analysis or reasoning of earlier
operations. There are exactly two reliable channels for passing information
forward:

1. **Declared `outputs`**, injected into a later prompt as `{{ prev_op.field }}`
   — deterministic; prefer this for structured data.
2. **The shared working directory** — one op writes a file, a later op reads it.
   Use this for large artifacts/code, not small structured values.

Conversation continuity is **partial and must not be relied on**: sequential
operations share a session (a later op _may_ see earlier turns), but operations
that run in parallel — or as loop iterations — get isolated sessions. So write
every operation prompt to **stand on its own**: inject the upstream `outputs` it
needs and state the task fully, rather than assuming the agent "remembers" what a
previous step did. This is also why the system prompt should stay small (it is
re-applied to every operation) and why structured `outputs` beat free-form
hand-offs.

---

## Structured hand-offs with `outputs`

Prefer typed `outputs` over writing scratch files — they are deterministic and
make downstream `when`/prompt references clean.

```yaml
discover:
  prompt: |
    Find the files that must change for: {{ feature }}.
    Return JSON: { "target_files": [...], "needs_migration": true|false }
  outputs:
    target_files: { type: list, description: Files to modify }
    needs_migration:
      { type: boolean, description: Whether a DB migration is needed }
```

Reference downstream: `{{ discover.target_files }}`,
`{{ discover.needs_migration }}`, `{{ discover.success }}`,
`{{ discover.skipped }}`. Always guard optional reads with a default:
`{{ discover.target_files | default([]) }}`.

Types: `string | integer | boolean | list | object`. Every field names its
`type`, nested `items` and `properties` included. Keep the block flat (no
`outputs.outputs` nesting). The declared outputs are the structured-output
contract: the runtime asks the model for exactly these fields. Do not add
`response_format` to an operation. ai-executor rejects a profile that carries it.

When the result has a complex shape (objects with members, arrays of objects),
put the whole block in a JSON Schema 2020-12 file and link it for all of the
operation's outputs instead of describing the shape field by field:

```yaml
assess:
  prompt: Score the ticket on every axis and return the result as declared.
  outputs: contracts/quality-analysis.schema.json
```

The file's root is an object schema. Each root property becomes an output
field, the root `required` list marks the required fields, and a property's
`description` and `default` become the field's. An optional `#/json/pointer`
or `#anchor` fragment selects the object inside a larger file. The path is
relative to the profile and stays inside the repository. Sibling files are
reachable through `$ref`. An operation links a file or declares its outputs
inline, never both: a `schema` key on a single field fails validation. See
`faire-agentic-workflows/it-support/contracts/` for an example.

---

## Per-operation overrides

Every operation can override the defaults. Use this for least-privilege and cost
control:

| Key               | Use                                                   |
| ----------------- | ----------------------------------------------------- |
| `model`           | Right-size per step (see `model-selection.md`).       |
| `permission_mode` | Always `acceptEdits`; `plan` is unusable (see below). |
| `enabled_mcps`    | Restrict to only the tools this step needs.           |
| `working_dir`     | Run a step in a specific directory (Jinja allowed).   |
| `web_enabled`     | Enable web search for research steps only.            |
| `timeout_seconds` | Raise for steps that compile or run tests.            |
| `on_error`        | `continue` to not abort the workflow (default: stop). |
| `retry_count`     | Retry flaky steps.                                    |

### Permission-mode progression

`acceptEdits` (apply edits, no per-file prompt) → `bypassPermissions` (full
autonomy, only on explicit user request). Faire policy: code never auto-escalates
to `bypassPermissions`.

**Do not use `plan`.** In ai-executor it blocks the operation's own MCP calls,
read-only ones included, so an analysis step cannot fetch what it exists to read.
It fails quietly — the operation returns a skip or nothing, every downstream
`when:` gate evaluates false, and the workflow reports success having done nothing
(`fetch_blocked_plan_mode` in `service:faire-bot-executor`). Keep a step read-only
by listing only read tools in its `enabled_mcps`, which is stronger than `plan` was
anyway.

---

## Jinja templating

```yaml
{{ feature }}                    # input var
{{ discover.target_files }}      # upstream output
{{ var | default("fallback") }} # safe default
{% if needs_migration %}…{% endif %}
{{ items | tojson }}            # serialize structured data into a prompt
```

Built-ins available at render time (observed): `working_dir`, `working_directory`,
`execution_dir`, `home_dir`, `date`, `datetime`, `timestamp`, `user`,
`system_env`, plus your `input_schema` fields and (in Samurai context)
`samurai_request_token` / `samurai_task_*`. Upstream operation outputs are
**not** in scope until that operation has actually run (see quirks below).

---

## Input schema and useful flags

Declare inputs so the profile is reusable via `--template-var key=value`. Flags
worth considering for code-gen workflows (you must implement their behavior in
prompts via Jinja — they are not framework built-ins):

- **`dry_run`** (default `false`): analyze and report without writing. Gate write
  steps with `when: not dry_run`.
- **`debug`** (default `false`): write reasoning/artifacts to `.scratchpad/` for
  audit.
- **`force_run`** (default `false`): ignore skip conditions on re-runs.

---

## Deterministic script operations (optional)

When a step is pure tooling (format, build, codegen via a script), use a `script`
operation instead of an LLM call — it's faster and deterministic:

```yaml
format:
  depends_on: [implement]
  script: ./scripts/format.sh # relative to the profile dir; .py uses current python
  args: { path: "{{ working_dir }}" }
```

Stdout becomes `{{ format.content }}`; a JSON object on stdout populates declared
`outputs`.

---

## Delegates (advanced)

A profile can delegate to other agents via `delegates: [package:agent]`, calling
them as `mcp__<package>__<agent_id>` tools. For most plan-execution workflows you
won't need this — a single profile with well-scoped operations is simpler.

---

## Runtime & validation quirks (observed)

Behaviors confirmed by running `faire-agent execute-profile` end-to-end — worth
knowing so you don't chase phantom errors:

- **`faire-agent validate` needs the network.** It fetches a remote schema and
  fails with `Failed to fetch schema … 404` when the sandbox can't reach it —
  that is not a problem with your YAML. Use a local `yaml.safe_load` +
  required-keys check instead.
- **`--list-operations` can't see upstream outputs.** It renders every prompt with
  only inputs + built-ins, so `{{ prev_op.field }}` raises
  `Template contains undefined variables: prev_op` (even with `| default(...)`).
  It's a list-time artifact — the real run resolves outputs correctly. Reserve
  `--list-operations` for single-op / input-only profiles, and pass the required
  `--template-var`s (it validates inputs first).
- **Short model names resolve to versioned ids at runtime** (e.g. `haiku` →
  `claude-haiku-4-5-…`), logged as `Using model: …`.
- **CLI `--permission-mode` only overrides the _default_.** Per-operation
  `permission_mode` in the YAML still wins, so an op pinned to `plan` cannot be
  rescued with `--permission-mode acceptEdits` — the YAML has to change.
- **`--output` JSON shape:** `execution_summary` `{total_operations,
successful_operations}`; `operations.<id>` `{success, skipped, error,
duration_ms, total_cost_usd, input_tokens, output_tokens, cached_input_tokens,
…declared outputs}`;
  plus a parallel `results[]` array with raw `response` / `structured_output` per
  step. Read declared outputs from the `operations.<id>` map.

---

## Quality checklist

- [ ] `name`, `description`, `operations`, `defaults` present; `author` set.
- [ ] System prompt is **short** (role + rules); step logic lives in op prompts.
- [ ] Operations form a DAG via `depends_on`; `parallel: true` for independent steps.
- [ ] Optional steps gated with `when`, not prose in prompts.
- [ ] Each step declares typed `outputs`; downstream reads use `| default(...)`.
- [ ] `defaults.enabled_mcps` is the union of every tool used; operations narrow it (they
      cannot widen it, and `[]` in `defaults` leaves every step toolless).
- [ ] No step uses `permission_mode: plan`.
- [ ] Every operation has a right-sized `model` with a one-line rationale comment.
- [ ] Variable inputs are in `input_schema` and passed via `--template-var`.
- [ ] `faire-agent validate` passes; `--list-operations` matches the plan.
