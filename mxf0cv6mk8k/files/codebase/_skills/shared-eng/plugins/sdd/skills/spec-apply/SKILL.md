---
name: spec-apply
description: >-
  Execute tasks from a completed spec — parse the DAG, create JIRA tickets, sync progress, and
  dispatch ready tasks to Samurai in parallel. Use when users say "apply my spec", "execute my
  tasks", "start implementation", "dispatch tasks", "run spec-apply", or when they have a
  completed tasks.md and want to begin execution.
allowed-tools:
  - AskUserQuestion
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Bash(gh:*)
  - Read
  - Write
  - Edit
  - mcp__jira__create_jira_issue
  - mcp__jira__fetch_jira_issue
  - mcp__jira__update_jira_issue
  - mcp__samurai__assign_work_to_samurai
metadata:
  product_area: AI_PLATFORM
  id: f8665202-32e1-44d5-aa77-64959b3ddcc0
  version: 2
---

# Spec Apply Skill

**Purpose:** Bridge the gap between a completed spec and actual parallel implementation. Parses the dependency graph in `tasks.md`, creates JIRA tickets, syncs progress on resume, and dispatches ready tasks to Samurai.

**Invocation:** `/spec-apply [spec-name] [--orca] [--retro]`

**Standalone skill** — not auto-triggered from `spec-continue`. Run it explicitly after `tasks.md` is complete.

---

## /spec-apply Flow (at a glance)

```mermaid
flowchart TD
  A["Start /spec-apply"] --> B["Resolve spec directory"]
  B --> C["Parse spec.json"]
  C --> D{"--orca flag passed?"}
  D -->|Yes| E["Skip Samurai auth check"]
  D -->|No| F["Verify Samurai auth (local mode only)"]
  E --> G["Check tasks.md exists"]
  F --> G
  G --> H["Parse tasks.md -> task_map"]
  H --> I["Validate DAG"]
  I --> J["Write handoff file: .specs/{spec_id}/.local/spec-apply/handoff.json"]
  J --> K["Generate task-dag.md"]
  K --> L{"User confirms DAG?"}
  L -->|No| M["Stop for edits"]
  L -->|Yes| N{"--orca flag passed?"}
  N -->|Yes| O["Invoke Orca /spec-to-plan with handoff path"]
  N -->|No| P{"--retro flag passed?"}
  O --> Q["Exit: Orca handoff mode complete (no JIRA/Samurai flow)"]
  P -->|Yes| R["Retro mode: capture-only deviations -> deviation-records.json + deviations.md"]
  R --> U
  P -->|No| S{"execution-state.json exists?"}
  S -->|No| T["Init mode: create epic/stories, init state, dispatch ready tasks"]
  S -->|Yes| U["Resume mode: sync status, recompute ready tasks, dispatch selected tasks"]
  T --> V["Persist state for iterative runs"]
  U --> V
```

## Prerequisites

**Both modes (`/spec-apply` with or without `--orca`):**

- `.specs/` directory must exist in the current working directory
- `tasks.md` must exist (only required artifact; `prd.md`, `frd.md`, `edd.md` are optional)
- `tasks.md` must be valid (pass `spec-validate`)

**Non-`--orca` local dispatch mode only:**

- JIRA MCP tools available: `jira:create_jira_issue`, `jira:fetch_jira_issue`, `jira:update_jira_issue`
- Samurai MCP tool available: `samurai:assign_work_to_samurai`
- Samurai MCP on `mcp-bot-api.faire.team` with a PAT (not localhost; see setup doc)

---

## Step 0: Find Spec (both modes)

### 0a — Find spec directory

**If user specifies a spec name:** look for `.specs/{name}/` or `.specs/*{name}*/`.

**Otherwise:** use most recently modified spec directory:

```bash
ls -dt .specs/*/ 2>/dev/null | head -1
```

- If multiple found → "Found {N} specs. Using most recent: {spec-name}. Specify a name to choose a different one."
- If none → "No specs found. Create one first: /spec-init" → **STOP**

### 0b — Parse spec.json

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/parse-spec.py .specs/{spec_id}/
```

- **Exit 0:** read and store output as `spec`
- **Exit 1:** surface error verbatim → **STOP**

`spec` shape:

```json
{
  "spec_id": "20260224-brand-false-oos-nudge",
  "version": "1.0",
  "name": "Brand False OOS Nudge",
  "description": "Adds a nudge to retailers when a brand has false OOS products",
  "jira_key": null,
  "jira_epic_url": null,
  "slack_channel": null,
  "execution_engine": null
}
```

`execution_engine` is `"orca"`, `"samurai"`, or `null` if unset (the field is written by Step 2d after handoff generation, so it is `null` on a first apply run and populated on subsequent runs).

All subsequent steps use `spec.*` — do not re-read `spec.json` directly.

---

## Step 0.5: Verify Samurai authentication (non-`--orca` mode only)

**Skip this entire step if `--orca` flag was passed.**

Ensure Samurai MCP uses `mcp-bot-api.faire.team` (not localhost) and includes a PAT in `Authorization: Bearer …` so dispatched PRs are attributed to you (not faire-pr-bot). Setup: [Assigning tasks to Samurai](https://www.notion.so/faire/Assigning-tasks-to-Samurai-background-agent-2542efb5c25a807d87b2c8ec1491f1d0).

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/check-portkey-auth.py
```

- **Exit 0:** `Samurai MCP is configured with mcp-bot and a PAT.` → proceed
- **Exit 1:** surface error verbatim → **STOP**

---

## Step 1: Validate Prerequisites (both modes)

Check that `tasks.md` exists:

```bash
ls .specs/{spec.spec_id}/tasks.md
```

**If missing:**

```text
❌ Cannot apply: tasks.md not found in .specs/{spec.spec_id}/

Run /spec-draft tasks to create the task breakdown first.
```

→ **STOP**

---

## Step 2: Parse and Validate DAG (both modes)

**Step 2a — Parse tasks.md into a flat task map:**

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/parse-tasks.py .specs/{spec.spec_id}/tasks.md
```

- **Exit 0:** read and store output as `task_map`
- **Exit 1:** surface error verbatim → **STOP**

`task_map` shape:

```json
{
  "spec_id": "...",
  "feature": "...",
  "phase_count": 1,
  "total_tasks": 4,
  "tasks": {
    "sdd.p1.db.1": {
      "title": "...",
      "priority": "P1",
      "depends_on": [],
      "repo": "git@github.com:Faire/backend.git",
      "description": "...",
      "code_pointers": [{ "action": "CREATE", "target": "...", "note": null }],
      "phase_id": 1,
      "group_id": "DB"
    }
  }
}
```

**Priority fallback:** `parse-tasks.py` automatically defaults tasks with no `priority` field to `"P1"`.

**Step 2b — Validate the DAG:**

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/check-dag.py .specs/{spec.spec_id}/tasks.md
```

- **Exit 0:** `✅ DAG is valid. {N} tasks, no cycles, no dangling references.` → proceed
- **Exit 1:** surface output verbatim → **STOP**

**Step 2c — Write file-based handoff JSON:**

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/parse-tasks.py \
  --spec-dir .specs/{spec.spec_id}/ \
  --output .specs/{spec.spec_id}/.local/spec-apply/handoff.json
```

- This writes a file-based handoff payload at the parse-tasks junction.
- Downstream execution engines (including Orca) can read this file to load a Plan.
- `.local/` is ephemeral (not git-tracked) and is regenerated on every `/spec-apply` run.
- Most `/spec-apply` runs do not need to read `schema/handoff.json`. Only consult it when implementing or debugging a downstream consumer that needs the exact field-level contract.

**Step 2d — Persist execution engine on `spec.json`:**

Immediately after handoff generation, write `execution_engine` on `.specs/{spec.spec_id}/spec.json`:

- Set to `"orca"` when `--orca` was passed.
- Otherwise set to `"samurai"`.
- Preserve all existing fields; only mutate/add the `execution_engine` key.

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/persist-execution-engine.py \
  --spec-dir .specs/{spec.spec_id}/ \
  --engine orca   # or samurai when --orca was not passed
```

- **Exit 0:** `✅ Set execution_engine to "{engine}" in .specs/{spec.spec_id}/spec.json` → proceed
- **Exit 1:** surface output verbatim → **STOP**

Error examples:

```text
❌ Invalid tasks.md: circular dependency detected between sdd.p1.be.1 and sdd.p1.be.2
Fix tasks.md and re-run /spec-apply.
```

```text
❌ Invalid tasks.md: task sdd.p1.fe.1 depends on sdd.p1.web_api.99 which does not exist
Fix tasks.md and re-run /spec-apply.
```

---

## Step 3: Generate Visual DAG (both modes)

Generate a Mermaid flowchart and save it to `.specs/{spec.spec_id}/task-dag.md`:

**Format:**

- One subgraph per phase/group: `subgraph P1_DB["Phase 1 · Database"]`
- Each node: `sdd_p1_db_1["[P0] sdd.p1.db.1 · Create exclusion table"]` (underscores in node IDs, colons not valid in Mermaid)
- Edges from `depends_on` relationships: `sdd_p1_db_1 --> sdd_p1_be_1`
- Direction: `flowchart TD` (top-down)

**Example output:**

````markdown
# Task DAG — {spec.name}

Generated by `/spec-apply` on {date}. Total: {N} tasks across {P} phases.

```mermaid
flowchart TD
  subgraph P1_DB["Phase 1 · Database"]
    sdd_p1_db_1["[P0] sdd.p1.db.1 · Create exclusion table"]
  end
  subgraph P1_BE["Phase 1 · Backend"]
    sdd_p1_be_1["[P0] sdd.p1.be.1 · Add feature flag"]
    sdd_p1_be_2["[P1] sdd.p1.be.2 · Add service layer"]
  end
  subgraph P1_FE["Phase 1 · Frontend"]
    sdd_p1_fe_1["[P1] sdd.p1.fe.1 · Build UI component"]
  end

  sdd_p1_db_1 --> sdd_p1_be_2
  sdd_p1_be_1 --> sdd_p1_be_2
  sdd_p1_be_2 --> sdd_p1_fe_1
```
````

**After saving `task-dag.md`**, present the DAG and ask for confirmation (follow the ask-user-question skill pattern):

```yaml
question: "Task DAG validated — {N} tasks across {P} phases. Review the dependency graph above, then proceed?"
header: "DAG Review"
multiSelect: false
options:
  - label: "Looks good, proceed (Recommended)"
    description: "Continue with the next steps"
  - label: "Cancel — I need to edit tasks.md first"
    description: "Exit /spec-apply. Edit tasks.md and re-run when ready."
```

If user cancels → "Cancelled. Edit tasks.md and re-run /spec-apply when ready." → **STOP**

---

## Step 3b: Optional Orca Plan handoff (after DAG confirmation)

Only after the user confirms the DAG in Step 3:

- If `--orca` was passed, invoke Orca:

```text
/spec-to-plan --handoff .specs/{spec.spec_id}/.local/spec-apply/handoff.json
```

Then exit `/spec-apply` successfully:

```text
✅ Orca handoff complete.
Skipped local JIRA/Samurai execution flow because --orca was passed.
```

Do **not** run Mode Detection, Init Mode, or Resume Mode when `--orca` is passed.
Do **not** run local JIRA/Samurai prerequisite checks, auth checks, or dispatch execution when `--orca` is passed.

If Orca invocation fails, surface the error and stop.

---

## Mode Detection

Prerequisite: only enter this section when `--orca` was **not** passed (the `--orca` path exits in Step 3b).

```bash
ls .specs/{spec.spec_id}/execution-state.json
```

- **Does not exist** → **Init Mode** — continue with `init-mode.md`, passing `spec` and `task_map`
- **Exists** → **Resume Mode** — continue with `resume-mode.md`, passing `spec` and `task_map`

---

## Retro Mode (`--retro`)

Retro mode is **capture-only**: it analyzes merged PRs against the original task plan and writes durable `deviation_record`s to spec-local files. It never mutates `tasks.md`, JIRA tickets, or the Orca Plan — plan mutation and Orca Plan resync are owned by the `/spec-plan-update` skill ([FD-336821](https://fairewholesale.atlassian.net/browse/FD-336821)), which consumes the records produced here.

Retro works for both execution engines (discovery is engine-specific; persistence is engine-independent):

- **Samurai/JIRA flow** (`/spec-apply --retro`): requires `.specs/{spec.spec_id}/execution-state.json`. If missing, print a clear error and stop. After retro completes, continue with **Resume Mode** (`resume-mode.md`).
- **Orca flow** (`/spec-apply --retro --orca`): discovers completed tasks + PR URLs via the `orca` CLI. Exits cleanly after retro (Orca manages its own execution; no resume step).

Continue with `retro-mode.md` for the full step-by-step flow, including the per-task subagent dispatch used to contain hallucination blast radius.

---

## Error Handling

| Condition                                     | Message                                                                                    | Recovery                                                                                         |
| --------------------------------------------- | ------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------ |
| `tasks.md` missing                            | "❌ Cannot apply: tasks.md not found. Run /spec-draft tasks first."                        | Run `/spec-draft tasks`                                                                          |
| Circular dependency in DAG                    | "❌ Invalid tasks.md: circular dependency between {A} and {B}."                            | Fix `tasks.md`, re-run                                                                           |
| Dangling dependency reference                 | "❌ Invalid tasks.md: task {A} depends on {B} which does not exist."                       | Fix `tasks.md`, re-run                                                                           |
| JIRA epic creation fails (non-`--orca` only)  | "❌ Failed to create JIRA epic: {error}. Check JIRA MCP connection."                       | Check MCP config                                                                                 |
| JIRA story creation fails (non-`--orca` only) | "⚠️ Failed to create ticket for {task_id}: {error}. Skipping — state saved."               | Re-run; idempotency key prevents duplicate                                                       |
| Samurai dispatch fails (non-`--orca` only)    | "⚠️ Samurai dispatch failed for {task_id}: {error}. Task remains pending."                 | Re-run to re-dispatch                                                                            |
| Samurai MCP misconfigured (non-`--orca` only) | stderr from `check-portkey-auth.py` (localhost URL, missing PAT, wrong host, or not found) | Follow Notion setup doc; run `faire auth && faire mcp sync cursor` (or: `faire mcp sync claude`) |
| `execution-state.json` corrupt                | "❌ State file is corrupt. Delete it to restart from init mode."                           | Delete and re-run                                                                                |
| No specs found                                | "No specs found. Create one first: /spec-init"                                             | Run `/spec-init`                                                                                 |

---

## State File Reference

**Location:** `.specs/{spec_id}/execution-state.json`

**Top-level fields (beyond standard metadata):**

- `ticket_creation_mode` — `"eager"` or `"lazy"` (default). Controls whether all tasks get JIRA tickets upfront or only those with 0–1 unsatisfied deps. Set during init, read on resume.

**Task statuses (lifecycle order):**

pending → ready → in_progress → completed → failed

- `pending` — awaiting deps (JIRA ticket may or may not exist yet depending on eligibility and mode)
- `ready` — computed on each run (not stored; derived from deps)
- `in_progress` — dispatched to Samurai
- `completed` — JIRA status "Done" (synced from JIRA)
- `failed` — JIRA status "Won't Do" or Samurai dispatch error
- `cancelled` — terminal; will not be dispatched. When written by `/spec-plan-update` with a non-null `replaced_by`, the task was superseded by a new task ID (`replaced_by` points to the successor).

**Note:** "ready" is a computed state derived from `pending` tasks whose all `depends_on` are `completed`. It is never written to disk.

**Retro records** (`deviation_record` field on a task entry) are **read-only advisory data** — retro never changes `status`, `depends_on`, or ticket fields. The authoritative deviation cache is `.specs/{spec_id}/.local/spec-apply/deviation-records.json`; the mirror onto `execution-state.json` is a convenience for the Samurai/JIRA flow only.

See `state-schema.json` for the full JSON schema.

---

## Integration Details

### JIRA MCP Tools

| Operation    | Tool                     | When                                                                                                                |
| ------------ | ------------------------ | ------------------------------------------------------------------------------------------------------------------- |
| Create Epic  | `jira:create_jira_issue` | Init: no existing epic (idempotenceKey prevents duplicates)                                                         |
| Create Task  | `jira:create_jira_issue` | Init + Resume: per eligible task (lazy: 0–1 unsatisfied deps; eager: all tasks; idempotenceKey prevents duplicates) |
| Fetch status | `jira:fetch_jira_issue`  | Resume: sync each in_progress task                                                                                  |
| Add comment  | `jira:update_jira_issue` | After Samurai dispatch                                                                                              |

### Samurai MCP Tool

| Operation     | Tool                             | When                    |
| ------------- | -------------------------------- | ----------------------- |
| Dispatch task | `samurai:assign_work_to_samurai` | Per selected ready task |

---

## Design Principles

- **Idempotent:** re-running never duplicates JIRA tickets; always syncs and resumes
- **Configurable JIRA creation:** users choose between **lazy** (default — tickets only for tasks with 0–1 unsatisfied deps, deeply-blocked tasks deferred) and **eager** (all tickets created upfront, useful for prototyping or stacked PRs). The choice is made once during init and persisted in `execution-state.json` as `ticket_creation_mode`. Resume runs honor the stored preference automatically; users can override explicitly.
- **Filesystem as source of truth:** `execution-state.json` lives alongside spec artifacts
- **JIRA as completion oracle:** task "done" means JIRA status "Done"
- **Local state is a cache:** synced from JIRA on every Resume run
- **Priority ordering:** P0 tasks always shown and dispatched first
- **Graceful degradation:** JIRA sync failure → warn, proceed with local state
- **Minimal prompts:** ask user only when a decision is needed (how many to dispatch)
- **Retro captures, `/spec-plan-update` mutates:** retro is a read-only post-hoc audit that persists `deviation_record`s to spec-local files; all plan mutation (editing `tasks.md`, JIRA + execution state for Samurai, or surgical Orca Plan mutations for Orca) is the responsibility of the [`spec-plan-update`](../spec-plan-update/SKILL.md) skill ([FD-336821](https://fairewholesale.atlassian.net/browse/FD-336821)). This single-source-of-change rule keeps retro idempotent and safe to re-run.

---

## Success Criteria

- [ ] Init mode creates `execution-state.json` with all tasks at `status: "pending"`
- [ ] Epic created in JIRA and stored in `spec.json.jira_key` and state file
- [ ] `spec.json` committed and PR opened after epic creation
- [ ] User is prompted for ticket creation mode (eager vs lazy) during init when deferred tasks exist; choice is persisted as `ticket_creation_mode` in `execution-state.json`
- [ ] Lazy mode: only eligible tasks (0–1 unsatisfied deps) get JIRA Story tickets at init; deeply-blocked tasks are deferred with `jira_key: null`
- [ ] Eager mode: all tasks get JIRA Story tickets at init regardless of dependency count
- [ ] Resume mode honors the persisted `ticket_creation_mode` and creates JIRA tickets for newly eligible tasks accordingly
- [ ] User can override `ticket_creation_mode` during resume by explicitly requesting a mode change
- [ ] `task-dag.md` generated with correct Mermaid syntax
- [ ] `--orca` mode invokes `spec-to-plan` only after DAG confirmation
- [ ] `--orca` mode exits after Orca handoff and does not run epic/story creation or dispatch logic
- [ ] Ready tasks computed correctly from `depends_on` graph
- [ ] Dispatched tasks stored with `samurai_request_token` and `dispatched_at`
- [ ] Resume mode syncs JIRA status for all `in_progress` tasks
- [ ] `status: "completed"` set when JIRA shows "Done"
- [ ] Re-running after partial init never creates duplicate JIRA tickets
- [ ] All-tasks-complete path shows celebration report and Analyze-phase next steps
- [ ] JIRA unavailability degrades gracefully (warn, don't crash)
