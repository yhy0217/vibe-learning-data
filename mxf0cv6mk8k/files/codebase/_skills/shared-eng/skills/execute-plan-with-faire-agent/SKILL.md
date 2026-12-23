---
name: execute-plan-with-faire-agent
description: >
  When you finish planning a code-generation task, offer to run it as a cost-optimal
  faire-agent workflow instead of editing files yourself — each step runs on the
  cheapest capable agent mode (haiku → sonnet → opus). Faire's "ultracode". Trigger
  when wrapping up a build/implementation plan, or on "execute this plan", "run as a
  workflow", "use faire-agent", or any ask for a cheaper way to run the work — even
  if "faire-agent" / "workflow" / "model" are never mentioned. Needs `faire-agent`
  installed with a connected client (works anywhere, not just sandboxes). Always ask
  the user to opt in first.
metadata:
  product_area: AI_TOOLS
  id: d5db9de3-d06a-43cd-b1ed-93b0cfa6d41b
  version: 4
  default_install: true
---

# Execute Plan With faire-agent

Execute a finished plan as a **cost-optimal faire-agent workflow**: encode it as a
DAG of operations and run each step on the cheapest agent mode that's capable
enough — mechanical steps on `haiku`, standard code-gen on `sonnet`, only the
genuinely hard reasoning on `opus`. This is Faire's take on "ultracode": move
between aptly-capable agent modes so the whole job is cheaper and faster without
losing quality where it matters, then hand back the finished code. One
`faire-agent execute-profile` call runs the plan; the profile is a scratch file
you delete afterward.

## When to use

Reach for this when **(1)** you've just finished planning an
implementation/code-generation task that decomposes into discrete steps, and
**(2)** `faire-agent` is available with at least one connected client (the gate in
step 1). It works anywhere those hold — local checkout, CI, or a remote sandbox.

- **Use it** for multi-file features, code-gen that also writes tests, plans with
  3+ steps, or whenever you want the work done cost-optimally.
- **Skip it** for a single small edit, research/read-only questions, interactive
  iteration, or when the user asks to implement directly — just edit files instead.

## Flow

### 1 · Confirm faire-agent is usable, then ask the user (both mandatory)

The only environment requirement is that `faire-agent` is installed **and** has at
least one connected AI client. Check both; if either fails, drop this skill and
implement directly.

```bash
# Every "not ready" path exits non-zero — only fall through when a client is confirmed.
command -v faire-agent >/dev/null || { echo "faire-agent missing — implement directly"; exit 1; }
# Prefer `check-clients` (exits 0 when ≥1 client is usable). Probe whether the
# subcommand exists rather than guessing from exit codes, so older builds that
# lack it fall back to `test-connection` cleanly.
if faire-agent check-clients --help >/dev/null 2>&1; then
  faire-agent check-clients >/dev/null 2>&1 || { echo "no connected client — implement directly"; exit 1; }
else
  faire-agent test-connection >/dev/null 2>&1 || { echo "no connected client — implement directly"; exit 1; }
fi
echo "faire-agent ready"
```

**Never author or run a workflow without explicit opt-in.** Ask the user to choose,
using whatever interactive prompt your harness offers (plain text is fine).
Recommend based on the actual plan size:

> I can run this as a **cost-optimal faire-agent workflow** (best for complex
> multi-step code-gen — runs each step on the cheapest capable model, reproducible,
> auto-cleaned) or **implement directly** (faster for small/iterative changes).
> This plan has [N steps / M files], so I'd suggest **[workflow / direct]**.

Continue only if they pick the workflow.

### 2 · Author the profile

Copy [`references/workflow-template.yaml`](references/workflow-template.yaml) to
`.faire-agent-plan/workflow.yaml` and adapt it. Read
[`references/authoring-guide.md`](references/authoring-guide.md) for the full
feature set (DAG, `depends_on`, `when`, loops, `outputs`, overrides, Jinja).

```bash
mkdir -p .faire-agent-plan   # write the profile here; deleted in step 6
```

- **One operation per logical step** (typical: `discover → design → implement → write_tests → verify`).
- **Wire the DAG with `depends_on`**; set `defaults.parallel: true` so independent steps run concurrently.
- **Make each op fully self-contained — assume it has no MCP/tool access.** At runtime it sees only its rendered prompt and the working dir, _not_ prior steps' reasoning and _not_ any MCP. Pad every prompt with the facts, paths, snippets, and conventions it needs to execute; pass upstream results via typed `outputs` read as `{{ prev_op.field }}`; don't rely on fetching anything at runtime.
- **Gate optional steps with `when:`** (e.g. `when: not dry_run`), not prose in the prompt.
- **Keep `system_prompt` small** (role + global rules); put step instructions in each op's `prompt`.
- **Don't design around MCPs.** Gather what each step needs while planning and embed it in the prompt. If an MCP genuinely is configured in your environment you may allow-list it in `enabled_mcps`, but never depend on it.
- **Put variable inputs in `input_schema`** so the profile is reusable via `--template-var`.

### 3 · Right-size the model per operation

This is the cost-optimal core: don't pay Opus for plumbing, don't starve hard
reasoning. Set `defaults.model: sonnet`, override per op. Full matrix in
[`references/model-selection.md`](references/model-selection.md).

| Operation kind                                          | Model              |
| ------------------------------------------------------- | ------------------ |
| Discovery, file listing, mechanical parsing, validation | `haiku`            |
| Standard code-gen, refactors, writing tests             | `sonnet` (default) |
| Multi-file features, tricky logic, harder code-gen      | `sonnet` (+effort) |
| Architecture, ambiguous design, hard debugging, review  | `opus`             |

Run `faire-agent models` for the live list. **Use base family names** (`sonnet`,
`opus`, `haiku`) in profiles — effort suffixes (`sonnet-high`) can trip
`validate`; if you need a specific effort, use an explicit `claude-*` id. Add a
one-line rationale comment above each `model:`.

### 4 · Pre-flight (network-free)

`faire-agent validate` needs the network and `--list-operations` can't resolve
upstream outputs — both throw expected errors in a network-restricted environment
(see Gotchas). Use a local check instead, then a dry-run smoke test:

```bash
python3 -c "import yaml; d=yaml.safe_load(open('.faire-agent-plan/workflow.yaml')); \
assert all(k in d for k in ('name','description','operations','defaults')), 'missing required key'; \
print('ok, operations:', list(d['operations']))"

# Smoke test: analysis runs, nothing is written (template gates writes on `when: not dry_run`).
faire-agent execute-profile .faire-agent-plan/workflow.yaml --working-dir "$(pwd)" --template-var dry_run=true
```

### 5 · Execute

```bash
faire-agent execute-profile .faire-agent-plan/workflow.yaml \
  --working-dir "$(pwd)" \
  --permission-mode acceptEdits \
  --template-var feature="<short description>" \
  --output .faire-agent-plan/result.json
```

- **Permission mode**: per-op `permission_mode` in the YAML is authoritative and
  always wins; `--permission-mode` only sets the default for ops that omit one.
  Use `plan` for analysis, `acceptEdits` for writes. Never auto-escalate to
  `bypassPermissions` (Faire policy) — only on explicit user request.
- **A step needs data it can't reach?** Prefer padding its prompt with that data —
  steps shouldn't rely on MCPs. Only if an MCP is genuinely required and available,
  point `FAIRE_MCP_CONFIG` at a bundled config (e.g.
  `.agent-profiles/samurai-mcp-config.json`) and allow-list it.
- **Long runs** (compile/tests): add `--timeout 10m`.

### 6 · Review, then delete the YAML (always)

1. Inspect the diff/new files, then `result.json`: `operations.<id>` carries each
   step's `success`/`skipped`/`error`/cost/tokens + declared outputs;
   `execution_summary` gives `total_operations`/`successful_operations`. Iterate
   and re-run if it doesn't satisfy the plan.
2. `rm -rf .faire-agent-plan` — **mandatory** whether the run passed, failed, or
   was abandoned. Reviewers/CI must never see the scratch profile.
3. Report what was generated and confirm the scratch dir is gone. The deliverable
   is the committed code, not the YAML.

## Gotchas that will bite you

- **`validate` → `Failed to fetch schema … 404`**: safe to ignore in a
  network-restricted environment. Any YAML-syntax/missing-key errors it prints
  _first_ are real — fix those.
- **`--list-operations` → `Template contains undefined variables: <op>`**:
  expected for a real DAG (it can't see upstream outputs at list time, even with
  `| default(...)`); the run resolves them fine. Only clean for single-op/input-only profiles.
- **Effort suffixes** (`sonnet-high`) may fail `validate` even though the runtime accepts them — prefer base names or `claude-*` ids.
- **`plan` is read-only** — code-gen steps need `acceptEdits`, or they silently write nothing.

## Checklist

- [ ] `faire-agent` available **and** ≥1 connected client; you're finishing a plan for a code-gen task.
- [ ] Got explicit user opt-in.
- [ ] DAG profile with `depends_on`, typed `outputs`, `when` gates; each prompt self-contained (no MCP reliance).
- [ ] Right-sized `model` per op with a one-line rationale; default `sonnet`, `opus` only for real reasoning.
- [ ] Local YAML pre-flight + `dry_run` smoke test passed.
- [ ] Ran with correct `--permission-mode` (`acceptEdits` for writes) and `--template-var`s.
- [ ] Reviewed generated code, then `rm -rf .faire-agent-plan`.
