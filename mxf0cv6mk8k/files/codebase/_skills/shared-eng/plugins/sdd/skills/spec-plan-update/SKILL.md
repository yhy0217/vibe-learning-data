---
name: spec-plan-update
description: >-
  Mid-execution plan updates for Samurai/JIRA and Orca specs — reconcile tasks.md, execution
  state, and upstream spec artifacts (PRD, FRD, EDD, test-spec) when scope changes. Proposes
  and applies surgical amendments to keep all spec documents internally consistent. For Orca
  specs, treats the remote Orca Plan as the source of truth and overwrites local tasks.md from
  Orca before proposing changes. Full-context mode scans recent GitHub PR activity for unlinked
  work, consumes retro deviation records, replaces in-flight tasks with successor IDs, and
  syncs JIRA (Samurai) or applies surgical Orca mutations via the Orca CLI (Orca). Use when
  users say "update my spec plan", "scope changed", "reconcile tasks", "sync with Orca/JIRA",
  "plan needs updating", "my requirements changed", "add tasks", "remove tasks", "replace
  tasks", "update my tasks", or when they describe mid-execution changes to requirements, task
  modifications, or need to add/remove/replace tasks in an active spec.
allowed-tools:
  - AskUserQuestion
  - Bash(python3 ${CLAUDE_SKILL_DIR}/scripts:*)
  - Bash(python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts:*)
  - Bash(python3 ${CLAUDE_SKILL_DIR}/../spec-draft/scripts:*)
  - Bash(python3 ${CLAUDE_SKILL_DIR}/../spec-validate/scripts:*)
  - Bash(gh:*)
  - Read
  - Write
  - Edit
  - Task
  - mcp__jira__create_jira_issue
  - mcp__jira__fetch_jira_issue
  - mcp__jira__update_jira_issue
  - mcp__jira__comment_on_jira_issue
  - mcp__slack-official__slack_read_channel
metadata:
  id: 25893191-ddd1-4037-b3ba-27198b80a1be
  version: 1
  product_area: AI_PLATFORM
---

# Spec Plan Update Skill

**Purpose:** Update `tasks.md`, `.specs/{spec_id}/execution-state.json`, dispatch targets, **and upstream spec artifacts (PRD, FRD, EDD, test-spec)** when the implementation plan changes mid-flight. When tasks are added, removed, or replaced, this skill also proposes and applies surgical amendments to keep the FRD's `FR-xxx` requirements, the EDD's design sections, the PRD's scope, and the test-spec's scenarios in sync with the task plan. Step 6 branches by `execution_engine`: Orca specs invoke Orca sync, while Samurai specs keep the existing JIRA flow. This skill consumes optional retro output from `/spec-apply --retro` (see [spec-apply/retro-mode.md](../spec-apply/retro-mode.md)).

**Invocation:** `/spec-plan-update [spec-name]`

**Prerequisites:**

- `.specs/{spec_id}/tasks.md` exists
- For Samurai specs: `.specs/{spec_id}/execution-state.json` exists (spec has been through `/spec-apply` init)
- For Orca specs (`spec.json` `execution_engine == "orca"`):
  - `faire` CLI available on PATH (the skill invokes `faire orca ...` against the **remote sandbox**, the common case; state is queried live, so no `execution-state.json` is required)
  - Active Faire SSO session — verify with `faire sso --check` (or `faire whoami`). If the check fails, run `faire sso` and complete the browser sign-in flow (CS sign-in may be required) before re-running the skill. If `faire orca` still rejects the session after a fresh `faire sso`, fall back to environment-targeted auth: `DEFAULT_ENV=staging faire auth` (or `faire auth --env staging`)
- JIRA MCP tools available (Samurai flow only)

---

## Non-goals

- **Long-lived `execution-state.json` for Orca specs** — Orca owns its own state. For the Orca branch, partition-state.py shells out to the Orca CLI on each run and writes a transient snapshot under `.local/spec-plan-update/orca-state-snapshot.json` that downstream scripts read via `--state-file`. The snapshot is regenerated every run and never persisted to git.
- **Initial Plan loading** — converting `handoff.json` into Plan YAML and loading it into Orca is the responsibility of the Orca `spec-to-plan` skill (invoked via `/spec-apply --orca`). This skill assumes the Plan already exists on the remote sandbox and only emits surgical mutations against it.

## Source-of-truth rules

- **Orca specs:** Orca remote is the source of truth for the task list. Step 1.5 reconciles `tasks.md` from `faire orca --agent plan show <plan_id>` (remote sandbox) before any user-driven proposal work. After reconciliation, the rest of the skill operates on a `tasks.md` that mirrors Orca by construction; user-driven add/modify/remove/replace operations are then layered on top via the Step 3 proposal subagent.
- **Samurai specs:** Local `tasks.md` + `execution-state.json` remain the source of truth. The Step 1.5 reconciliation is skipped — there is no upstream task store to reconcile against.

---

## High-level flow

```mermaid
flowchart TD
  A["Start /spec-plan-update"] --> B["Resolve spec + read execution_engine"]
  B --> RC{"engine == orca?"}
  RC -->|Yes| RE["Step 1.5: fetch-orca-tasks.py (faire orca --agent plan show) + compute-task-diff.py + ask-user-question → reconcile tasks.md from Orca"]
  RC -->|"No (samurai)"| C
  RE --> C["partition-state.py (--engine samurai|orca) — frozen/replaceable/mutable"]
  C --> CL["check-context-availability.py — print availability checklist"]
  CL --> MQ["ask-user-question: Fast vs Full context mode"]
  MQ -->|Full| FC["Run discover-related-prs.py + relevance scoring → candidates.json"]
  MQ -->|Fast| D
  FC --> SP["slack-preprocess subagent → slack-context.json (when channel set)"]
  SP --> D["Read deviation-records.json + candidates.json + slack-context.json + user change description + upstream artifacts"]
  D --> E["Subagent: emit proposal.json (task changes + artifact_amendments)"]
  E --> F["validate-proposal.py + validate-amendments.py"]
  F --> G["ask-user-question: approve TASK mutations"]
  G -->|No| H["Stop; keep proposal under .local/spec-plan-update/"]
  G -->|Yes| I["apply-proposal.py (Samurai: jira-actions.json | Orca: orca-mutations.json)"]
  I --> J["bump-spec-version.py + serialize-tasks.py + parse-tasks.py + update-state.py"]
  J --> EC{"engine == orca?"}
  EC -->|Yes| OM["Step 6j: execute orca-mutations.json via faire orca task edit/delete + faire orca add"]
  EC -->|No| GA
  OM --> GA["ask-user-question: approve ARTIFACT amendments"]
  GA -->|Skip| GB["Keep proposal for manual editing"]
  GA -->|Yes| GC["Parallel sub-agents: apply-amendments.py --artifact per doc"]
  GC --> GD["Post-apply validation (validate_tasks.py + validate_references.py + check_staleness.py)"]
  GD --> O["Recommend /spec-apply resume"]
  GB --> O
```

---

## Step 0 — Resolve spec directory

The user may invoke this skill with or without a `[spec-name]` argument. When the name is omitted, ask the user to confirm which spec they want to update by presenting the spec name and ID (e.g., "Update plan for Brand False OOS Nudge (20260415-false-oos-nudge)?") — silently picking the most-recent spec leads to plan updates against the wrong project.

### 0a — Spec name supplied on the invocation

If the user passed `[spec-name]`, resolve it directly: look for an exact `.specs/{name}/` directory, otherwise the unique `.specs/*{name}*/` (case-insensitive substring match). If multiple spec ids match, fall through to the interactive picker (0b) with that subset.

### 0b — No spec name supplied → interactive picker

Run the candidate enumerator and partition specs into "yours" (where you have at least one commit) vs. "other" (everything else):

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/list-candidate-specs.py
```

Output shape (see [`scripts/list-candidate-specs.py`](scripts/list-candidate-specs.py) for the full contract):

```jsonc
{
  "user_email": "dmamujee@faire.com",
  "your_specs": [
    {
      "spec_id": "20260415-false-oos-nudge",
      "name": "Brand False OOS Nudge",
      "path": ".specs/20260415-false-oos-nudge",
      "user_last_commit": "2026-04-22T13:11:09+00:00",
      "dir_mtime": "2026-04-26T08:04:01Z",
    },
  ],
  "other_specs": [{ "spec_id": "...", "user_last_commit": null, ... }],
  "total": 7,
}
```

`your_specs` is sorted by `user_last_commit` descending; `other_specs` is sorted by directory `mtime` descending. The script never errors on a missing `.specs/` root or unauthored spec; it just returns empty groups.

Then drive an interactive picker (follow the ask-user-question skill pattern) based on the candidate set:

- **0 candidates:** Stop with `No specs found. Create one first: /spec-init`.
- **1 candidate:** Single yes/no confirmation: `Update plan for {name} ({spec_id})?` Stop on "No".
- **≥2 candidates:** Render `your_specs` first (labels: `{name} ({spec_id}) — last touched {user_last_commit}`), then `other_specs` (labels: `{name} ({spec_id})`), then a final `None — cancel` option. If `your_specs` is empty, render entries flat with a header `No specs found with your commits ({user_email}). Showing all specs.` Stop if cancel. When `your_specs` has exactly one entry and `other_specs` is non-empty, mark that single entry as the default so a single keystroke confirms it.

After the user picks, parse `spec.json` for downstream metadata:

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/parse-spec.py {selected_path}/
```

Use the resulting `spec.spec_id` and `spec.name` for the rest of the skill.

---

## Step 1 — Preconditions

Read `execution_engine` from `.specs/{spec_id}/spec.json`. Default to `"samurai"` when absent for backward compatibility.

### Samurai/JIRA flow (`execution_engine != "orca"`)

1. `execution-state.json` must exist. If missing, stop: run `/spec-apply` init first.

2. Capture partition JSON for the subagent:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/partition-state.py --spec-dir .specs/{spec_id}
```

### Orca flow (`execution_engine == "orca"`)

The Orca-side projection contract (status mapping, slug conventions, plan payload schema) is owned by the Orca plugin's [`sdd-bridge`](https://github.com/Faire/orca/tree/main/plugins/orca/skills/sdd-bridge) skill. SDD shells out to the bridge via `_orca_client` and consumes the projected task map directly.

1. The `faire` CLI must be on PATH **and** the user must have an active Faire SSO session. Quick check:

   ```bash
   faire sso --check 2>/dev/null || faire whoami 2>/dev/null
   ```

   If both fail, stop and instruct the user to run `faire sso` (which may open a browser for CS sign-in) before re-running this skill. If `faire orca` still rejects the session after a fresh SSO, fall back to `DEFAULT_ENV=staging faire auth` (or `faire auth --env staging`). By default the skill targets the **remote Faire sandbox** via the `faire orca` wrapper. (A future enhancement may expose a local-orca toggle; for now remote is the canonical case.)

2. Capture partition JSON for the subagent and write the transient state snapshot:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/partition-state.py \
  --spec-dir .specs/{spec_id} \
  --engine orca
```

This fetches the live Plan via the shared `_orca_client.fetch_orca_tasks` (`faire orca --agent --json plan show <plan_id> --view=sdd`). Orca resolves each task's `coding_status` / `queue_state` to the SDD partition vocabulary (`completed` / `in_progress` / `pending` / `failed`) and reverse-slugifies task ids back to SDD's `P{n}.{GROUP}.{m}` form. The synthetic state lands at `.specs/{spec_id}/.local/spec-plan-update/orca-state-snapshot.json`. Steps 4 and 6b read that snapshot via their `--state-file` flag — no other downstream script changes needed.

Because the Orca SDD view keys the synthetic state on SDD task ids, post-reconciliation (Step 1.5 below) every projected task maps cleanly onto a known task in `tasks.md`.

---

## Step 1.5 — Orca task reconciliation (Orca only)

Skip this step entirely for Samurai specs (`execution_engine != "orca"`).

For Orca specs, before any context-gathering, treat **Orca remote as the source of truth** for the task list. Run the reconciliation pipeline to detect tasks added, removed, or modified in Orca since the spec was last touched, present the diff to the user, and overwrite `tasks.md` from Orca on approval.

See [`references/orca-reconciliation.md`](references/orca-reconciliation.md) for the full pipeline (fetch via `faire orca --agent --json plan show <plan_id> --view=sdd`, diff schema, user confirmation options, post-approval apply sequence, and edge cases).

If the diff is empty (`compute-task-diff.py` reports `is_empty: true`), skip silently and continue to Step 1.6 — there is nothing to reconcile.

---

## Step 1.6 — Context availability + mode

Before gathering context, probe what context sources are available so the user can decide whether to run a full discovery sweep or stay lightweight.

### Probe availability

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/check-context-availability.py \
  --spec-dir .specs/{spec_id}
```

The script emits a JSON report and prints a human-readable checklist:

```text
Available context for {spec_id}:
  [OK]   Retro deviations: 3 records (2d old)
  [WARN] Retro stale (>7d): re-run /spec-apply --retro?
  [OK]   Slack #spec-channel configured (id=C0123ABCD)
  [SKIP] Slack: no channel configured in spec.json
  [OK]   Discover-work candidates: 5 PRs (1d old)
  [MISS] Discover-work: no candidates.json — full mode will scan PRs now
```

The JSON report includes `sources.deviation_records` (present, stale_days, record_count), `sources.discover_candidates` (present, candidate_count), and `sources.slack_channel` (configured, channel_id). Print the human-readable checklist verbatim so the user can spot stale or missing data before deciding.

### Choose context mode

Present the user with two options (follow the ask-user-question skill pattern):

| Option                                                                              | Resolves to                                                                                                          |
| ----------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| `Fast — just my description`                                                        | Skip GitHub discovery; only consume deviations + Slack + the user's description in Step 2.                           |
| `Full context — scan GitHub PRs + Slack + retro` ★ (when retro or candidates exist) | Run the inline discovery pipeline below before falling into Step 2. Always offered, even when no context is present. |

★ Pre-select `Full context` as the default whenever discovery candidates are absent or stale (>7d). Otherwise leave the default on `Fast`.

### Full-context inline discovery (only when "Full context" is chosen)

When the user picks "Full context", run the bundled discovery pipeline before Step 2. Read [`references/discovery-pipeline.md`](references/discovery-pipeline.md) and follow its GitHub auth preflight, interactive lookback window + author config, `discover-related-prs.py` prefilter, subagent relevance scoring, `candidates.json` write, and privacy rules.

If the agent already has a fresh `candidates.json` (≤7d old), skip the pipeline and proceed to Step 2.

---

## Step 2 — Gather context

- User's **free-form** description of what changed (required).
- Optional: `.specs/{spec_id}/.local/spec-apply/deviation-records.json` and `deviations.md` from retro.
- Optional: `.specs/{spec_id}/.local/spec-discover-work/candidates.json` from the inline Step 1.6 Full-context run — pre-scored candidate PRs to consider as `add` operations.
- **Slack context (pre-processed, not raw).** If `spec.json` has a non-null `spec.slack_channel.id`, follow the Slack pre-processing sub-step below to extract structured signals before handing them to the Step 3 subagent. If `slack_channel` is `null`, skip silently — Slack is optional infrastructure, not a precondition.
- Current `tasks.md` and `execution-state.json` (Read).
- **Upstream spec artifacts** — Read `prd.md`, `frd.md`, `edd.md`, and `test-spec.md` (when present). The Step 3 subagent uses these to detect existing FR-xxx coverage, EDD section structure, and test scenario coverage when proposing artifact amendments.

**Soft-suggest (if Step 1.6 produced misses):**

- If deviation records are missing, mention that `/spec-apply --retro` improves accuracy; do not block.
- If `candidates.json` is missing **and** the user picked Fast mode, mention that re-running with Full mode surfaces unlinked PRs; do not block.

### Slack pre-processing

If `spec.json` has a non-null `slack_channel.id`, pre-process recent Slack messages into structured JSON before handing them to the Step 3 subagent. See [`references/slack-preprocessing.md`](references/slack-preprocessing.md) for the time-based fetch, subagent contract (`slack-context.json` schema), and error handling. If pre-processing fails, fall back to no Slack context — Slack is supporting evidence, not a precondition.

---

## Step 3 — Subagent proposal (Task tool, `generalPurpose`)

Dispatch one subagent with readonly tools only. It returns **only** JSON matching the proposal contract (no prose). The proposal includes both task mutations (`changes`) and `artifact_amendments` (proposed edits to PRD/FRD/EDD/test-spec). Save JSON to:

`.specs/{spec_id}/.local/spec-plan-update/proposal.json`

Read [`references/proposal-contract.md`](references/proposal-contract.md) for the required JSON schema, partition field rules (`frozen`/`replaceable`/`mutable`/`other`), and guidance on consuming `candidates.json` and `slack-context.json`. Use this schema to structure the subagent's output. See [`references/artifact-amendments.md`](references/artifact-amendments.md) for the `artifact_amendments` schema, per-artifact actions, and subagent rules for proposing amendments.

---

## Step 4 — Validate

Run both validators. Validate the task-level proposal first, then the artifact amendments. Both must pass.

### 4a — Validate proposal (task mutations)

For **Samurai** specs:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/validate-proposal.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json
```

For **Orca** specs, point `--state-file` at the snapshot written by Step 1:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/validate-proposal.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json \
  --state-file .specs/{spec_id}/.local/spec-plan-update/orca-state-snapshot.json
```

### 4b — Validate artifact amendments

Runs for **both** engines (no `--state-file` distinction — amendments are independent of `execution_engine`):

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/validate-amendments.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json
```

`validate-amendments.py` checks FR-xxx ID uniqueness, descope/modify target existence, EDD section references, `linked_task_ids` against the proposal's final task set, and `covers_frs` against the post-amendment FR set. See [`references/artifact-amendments.md`](references/artifact-amendments.md#validation-step-4) for the full check list.

Exit 1 from either validator → surface stderr and stop.

---

## Step 5 — User confirmation: task mutations (follow ask-user-question skill pattern)

Present `proposal.summary` and a short bullet list of **task mutations only** (`add`/`modify`/`remove`/`replace` with task IDs and titles). Artifact amendments are presented separately in Step 6g, after task mutations have applied successfully.

Follow the [`ask-user-question`](../ask-user-question/SKILL.md) skill pattern:

- Approve and apply task changes (recommended)
- Discard — keep proposal file for editing

---

## Step 6 — Apply (after approval)

### 6.0 — Branch by execution engine

Read `execution_engine` from `.specs/{spec_id}/spec.json` at the start of Step 6 to determine the dispatch path. Steps 6a, 6b, 6d, and 6e run for **both** engines. Only Steps 6c (JIRA dispatch) and 6f (JIRA execution-state merge) are Samurai-specific. Step 6j (Orca mutation execution) is Orca-specific.

- If `execution_engine == "orca"`: run Steps 6a → 6b → 6d → 6e → 6j, skip Steps 6c and 6f. Step 6b reads the transient `orca-state-snapshot.json` written in Step 1 and emits `orca-mutations.json` (action: `edit`/`delete`/`add` with task slugs). Step 6j then executes each mutation against the remote Plan via `faire orca --agent task edit/delete` and `faire orca --agent add` — see the `--out-orca-mutations` flag below.
- If `execution_engine == "samurai"`: run the existing Step 6a–6f Samurai/JIRA flow unchanged.
- If `execution_engine is absent`: default to the Samurai/JIRA flow for backward compatibility.

### 6a — Bump `spec.json` version (minor patch)

Idempotence keys for **new** JIRA tickets use `{spec_id}-{spec_version}-{task_id}`.

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/bump-spec-version.py --spec-dir .specs/{spec_id}
```

Read `spec.json` for the new `version` string.

### 6b — Materialize task map + state artifacts

For **Samurai** specs:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/apply-proposal.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json \
  --out-tasks-json .specs/{spec_id}/.local/spec-plan-update/task-map.json \
  --out-state-merge .specs/{spec_id}/.local/spec-plan-update/state-merge.json \
  --out-state-patch .specs/{spec_id}/.local/spec-plan-update/state-patch.json \
  --out-new-tasks .specs/{spec_id}/.local/spec-plan-update/new-tasks.json \
  --out-jira-actions .specs/{spec_id}/.local/spec-plan-update/jira-actions.json
```

For **Orca** specs, add `--state-file` pointing at the snapshot from Step 1, plus `--plan-id` and `--out-orca-mutations` so Step 6j has its work list:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/apply-proposal.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json \
  --state-file .specs/{spec_id}/.local/spec-plan-update/orca-state-snapshot.json \
  --out-tasks-json .specs/{spec_id}/.local/spec-plan-update/task-map.json \
  --out-state-merge .specs/{spec_id}/.local/spec-plan-update/state-merge.json \
  --out-state-patch .specs/{spec_id}/.local/spec-plan-update/state-patch.json \
  --out-new-tasks .specs/{spec_id}/.local/spec-plan-update/new-tasks.json \
  --out-jira-actions .specs/{spec_id}/.local/spec-plan-update/jira-actions.json \
  --plan-id <plan_id> \
  --out-orca-mutations .specs/{spec_id}/.local/spec-plan-update/orca-mutations.json
```

Read [`references/orca-mutations.md`](references/orca-mutations.md) for the `--out-orca-mutations` JSON schema, `plan_id` derivation, replace semantics, and the list of outputs discarded for Orca specs (only `task-map.json` and `orca-mutations.json` are consumed downstream).

### 6c — JIRA — follow `jira-actions.json`

Process each action type (machine-readable hints; execute in order):

| Action / kind  | Behavior                                                                                                                                 |
| -------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `create`       | `jira:create_jira_issue` — Task under epic; `idempotenceKey: "{spec_id}-{spec_version}-{task_id}"`; labels `sdd-apply`, `spec-{spec_id}` |
| `update`       | `jira:update_jira_issue` — Refresh description from `tasks.md`; add comment citing plan version                                          |
| `jira_wont_do` | Move to Won’t Do + comment (remove pending, supersede in_progress)                                                                       |
| `replace`      | Old ticket Won’t Do + comment with **successor** ticket key after create                                                                 |

**PR URLs:** For `replace`, if the old task has open `pr_urls`, print them and ask the user to close or repoint branches manually — the skill does not call `gh` to close PRs.

### 6d — Write `tasks.md` from task map

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/serialize-tasks.py \
  --spec-dir .specs/{spec_id} \
  --task-map .specs/{spec_id}/.local/spec-plan-update/task-map.json \
  --output .specs/{spec_id}/tasks.md
```

Then:

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/check-dag.py .specs/{spec_id}/tasks.md
```

### 6e — Regenerate handoff + DAG

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/parse-tasks.py \
  --spec-dir .specs/{spec_id}/ \
  --output .specs/{spec_id}/.local/spec-apply/handoff.json
```

Regenerate `task-dag.md` using the same Mermaid rules as [spec-apply/SKILL.md Step 3](../spec-apply/SKILL.md).

### 6f — Merge execution state

1. Patch **existing** task IDs:

```bash
python3 ${CLAUDE_SKILL_DIR}/../spec-apply/scripts/update-state.py \
  --spec-dir .specs/{spec_id} \
  --updates .specs/{spec_id}/.local/spec-plan-update/state-patch.json
```

2. Insert **new** task IDs (successors and pure adds):

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/merge-state-tasks.py \
  --spec-dir .specs/{spec_id} \
  --tasks .specs/{spec_id}/.local/spec-plan-update/new-tasks.json
```

3. For each newly created JIRA Story, merge `jira_key` / `jira_ticket_url` into the matching task  
   (second `update-state.py` pass or small manual patch file).

### 6j — Execute Orca mutations (Orca only)

**Confirmation prompt (required before executing).** Present the user with an explicit confirmation before pushing changes to the remote Orca plan. Follow the [`ask-user-question`](../ask-user-question/SKILL.md) skill pattern:

> This will push changes to the remote Orca plan (`<plan_id>`) on the Faire sandbox:
>
> - Edit: {N} task(s) — {slugs}
> - Delete: {N} task(s) — {slugs} (not easily reversible)
> - Add: {N} task(s) — {slugs}
> - **Approve and push to Orca remote** (recommended)
> - **Abort** — keep `orca-mutations.json` for manual execution

If the user aborts, stop and preserve `orca-mutations.json` under `.local/spec-plan-update/` for manual execution. Do not proceed to Step 6g.

**Execution.** Read [`references/orca-mutations.md`](references/orca-mutations.md) for the per-action CLI invocation table (`edit`/`delete`/`add`) and PR URL handling on `replaced_by` deletes. The Orca-side mutation contract (slug conventions, CLI flags, auth/retry behavior when `faire` SSO expires mid-batch) is owned by the [`sdd-bridge`](https://github.com/Faire/orca/blob/main/plugins/orca/skills/sdd-bridge/SKILL.md) skill.

### 6g — User confirmation: artifact amendments (follow ask-user-question skill pattern)

After task mutations have applied successfully, present the proposed artifact amendments grouped by document. This step runs for **both** engines.

For each artifact in `proposal.artifact_amendments` with `needed: true`, list each amendment action and target. For artifacts with `needed: false`, note as "no changes".

Follow the [`ask-user-question`](../ask-user-question/SKILL.md) skill pattern:

- Approve and apply artifact amendments (recommended)
- Skip — keep proposal.json for manual editing later
- Discard amendments

If the user skips or discards, proceed directly to Step 7 (hand off) without applying amendments.

### 6h — Apply artifact amendments (parallel sub-agents)

On approval, dispatch one sub-agent (`Task` tool, `generalPurpose`) per artifact with `needed: true`:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/apply-amendments.py \
  --spec-dir .specs/{spec_id} \
  --proposal .specs/{spec_id}/.local/spec-plan-update/proposal.json \
  --artifact {artifact_key}
```

See [`references/artifact-amendments.md`](references/artifact-amendments.md#apply-amendments-step-6h) for sub-agent dispatch rules, `.bak` backup behavior, per-amendment outcome tracking, and how to surface `skipped` outcomes in Step 7.

### 6i — Post-apply validation (advisory)

Run `validate_tasks.py`, `validate_references.py`, and `check_staleness.py` as a sanity gate. Warn but do not block. See [`references/artifact-amendments.md`](references/artifact-amendments.md#post-apply-validation-step-6i--sanity-gate) for commands. List any errors under a **Post-apply warnings** heading.

---

## Step 7 — Hand off

Print a summary listing task mutations and artifact amendments:

```text
● Plan update applied. New spec version: {version}
  tasks.md: {N} added, {N} removed, {N} replaced
  frd.md: {N} FR added ({FR-IDs}), {N} FR descoped ({FR-IDs})
  edd.md: {N} section added ({section names})
  test-spec.md: {N} scenario added, {N} removed, coverage table updated
  prd.md: no changes
  [Skipped amendments: {artifact}[{idx}] {action} — {detail}]
  [Post-apply warnings: {N} errors, {N} stale refs]
```

**Branch the "Next" line by execution engine:**

- **Orca specs:** `Orca plan updated — no further dispatch needed. Changes are live on the remote plan.`
- **Samurai specs:** `Next: run /spec-apply to resume dispatch and sync (resume mode).`

Omit lines for artifacts with no amendments (`needed: false`). Include `Skipped amendments` and `Post-apply warnings` lines only when applicable.

---

## Design rules

- **Retro captures; plan-update mutates** — aligns with spec-apply retro-mode.
- **Completed tasks are immutable** in `tasks.md`.
- **In-flight / failed tasks are replaced**, not edited in place: old JIRA → Won’t Do; new task ID + new ticket.
- **Superseded tasks** are marked `status: "cancelled"` with a non-null `replaced_by` pointing at the successor task ID; written only by this skill. See [state-schema.json](../spec-apply/state-schema.json).

---

## Error handling

| Condition                                 | Action                                                                                                                          |
| ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| No `execution-state.json` (Samurai)       | Stop — init spec-apply first                                                                                                    |
| `validate-proposal.py` fails              | Fix proposal JSON                                                                                                               |
| `validate-amendments.py` fails            | Fix `artifact_amendments` in proposal JSON                                                                                      |
| JIRA MCP error                            | Warn; list pending manual JIRA steps                                                                                            |
| `check-dag.py` fails after serialize      | Restore `tasks.md` from git; fix proposal                                                                                       |
| `apply-amendments.py` fails               | Restore from `.bak` files; fix proposal amendments                                                                              |
| `faire orca` auth error during Step 6j    | Stop; run `faire sso`; re-run `/spec-plan-update` (reconciliation in Step 1.5 detects partial apply)                            |
| `faire orca task edit/delete/add` failure | Stop on first error; report which mutation failed; remaining mutations are unapplied — re-run after fixing or applying manually |
| Post-apply validation warnings            | Surface to user; do not block                                                                                                   |

---

## Success criteria

- [ ] `proposal.json` validates (both `validate-proposal.py` and `validate-amendments.py`) and user explicitly approved task mutations
- [ ] `tasks.md` parses; DAG valid
- [ ] `spec.json` version bumped
- [ ] JIRA reflects add/modify/remove/replace (Samurai) **or** Orca Plan reflects add/modify/remove/replace via Step 6j mutations (Orca)
- [ ] `execution-state.json` schema-valid after `update-state` + `merge-state-tasks` (Samurai only)
- [ ] Upstream artifacts (PRD/FRD/EDD/test-spec) amended where `needed: true` and user approved; `.bak` backups created
- [ ] Post-apply validation warnings surfaced to user
- [ ] User told to run `/spec-apply` resume
