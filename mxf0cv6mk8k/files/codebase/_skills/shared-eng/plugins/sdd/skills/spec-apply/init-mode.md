# Spec Apply — Init Mode (First Run)

Entered when `.specs/{spec.spec_id}/execution-state.json` does not exist.

**Inputs from Steps 0–3:**

| Variable   | Source                                       | Key fields                                                               |
| ---------- | -------------------------------------------- | ------------------------------------------------------------------------ |
| `spec`     | `${CLAUDE_SKILL_DIR}/scripts/parse-spec.py`  | `spec_id`, `version`, `name`, `description`, `jira_key`, `jira_epic_url` |
| `task_map` | `${CLAUDE_SKILL_DIR}/scripts/parse-tasks.py` | `tasks`, `total_tasks`, `phase_count`                                    |

---

## Step 1: Create JIRA Epic (if needed)

**If `spec.jira_key` is already set:** use it as the parent epic key. Derive the URL as
`https://fairewholesale.atlassian.net/browse/{spec.jira_key}`. If `spec.jira_epic_url` is null,
backfill it in `spec.json` now. Skip epic creation.

**If `spec.jira_key` is null:** create an Epic:

```text
jira:create_jira_issue({
  issuetype: "Epic",
  summary: "{spec.name}",
  description: "Spec: {spec.spec_id}\n\nFeature: {spec.description}\n\nArtifacts:\n- prd.md\n- frd.md\n- edd.md\n- tasks.md\n\nTotal tasks: {task_map.total_tasks}",
  assigneeEmail: "{git config user.email}",
  idempotenceKey: "sdd-epic-{spec.spec_id}"
})
```

Use the `issueKey` and `issueUrl` returned directly by the tool. Store them in
`spec.json` → `spec.jira_key` and `spec.jira_epic_url`.

**Commit and PR for `spec.json` update:**

```bash
git add .specs/{spec.spec_id}/spec.json
git commit -m "chore(spec): link {spec.spec_id} to JIRA epic {epic_key}"
git push -u origin HEAD
gh pr create \
  --title "chore(spec): link {spec.spec_id} to JIRA epic {epic_key}" \
  --body "Links spec {spec.spec_id} to JIRA epic {epic_key}. Created by /spec-apply." \
  --label "sdd-apply"
```

---

## Step 2: Choose Ticket Creation Mode and Initialize State

### 2a — Compute eligible tasks (dry run)

Save the `task_map` JSON (from Step 2a of SKILL.md) to a temporary file, then compute
which tasks are eligible under the default lazy strategy:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-jira-eligible-tasks.py --task-map task_map.json
```

- **Exit 0:** read and store output as `eligible_result`
- **Exit 1:** surface error verbatim → **STOP**

### 2b — Ask user for ticket creation mode (only when there are deferred tasks)

**If `eligible_result.counts.deferred == 0`:** all tasks are already eligible — set
`ticket_creation_mode` to `"lazy"` and skip the prompt.

**If `eligible_result.counts.deferred > 0`:** present a choice:

```yaml
question: "{eligible_result.counts.eligible} tasks are eligible for JIRA tickets now. {eligible_result.counts.deferred} tasks have 2+ blocking dependencies and would be deferred. How should tickets be created?"
header: "Ticket Creation Strategy"
multiSelect: false
options:
  - label: "Create all tickets now (Recommended for prototyping)"
    description: "Creates JIRA tickets for all {task_map.total_tasks} tasks upfront — useful for stacked PRs or dispatching all work at once"
  - label: "Lazy — only eligible tasks (Recommended for iterative execution)"
    description: "Creates tickets for {eligible_result.counts.eligible} tasks now; remaining tickets created automatically as dependencies complete"
```

- If user picks **"Create all tickets now"**: set `ticket_creation_mode` to `"eager"` and
  re-run with `--all` to get the updated result:
  ```bash
  python3 ${CLAUDE_SKILL_DIR}/scripts/compute-jira-eligible-tasks.py --task-map task_map.json --all
  ```
  Read and store the new output as `eligible_result` (all tasks now in `eligible`, none in `deferred`).
- If user picks **"Lazy"**: keep `ticket_creation_mode` as `"lazy"` and use the original `eligible_result`.

### 2c — Initialize execution-state.json (Skeleton)

Write the spec-level skeleton, including the chosen `ticket_creation_mode`:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/init-execution-state.py \
  --spec-dir .specs/{spec.spec_id} \
  --spec-id {spec.spec_id} \
  --feature "{spec.name}" \
  --epic-key {epic_key} \
  --epic-url {epic_url} \
  --ticket-creation-mode {ticket_creation_mode}
```

- **Exit 0:** `✅ Wrote .specs/{spec.spec_id}/execution-state.json` → proceed
- **Exit 1:** surface error verbatim → **STOP**

This writes the skeleton with `tasks: {}` and the persisted mode. Tasks are populated in Step 4.

---

## Step 3: Create JIRA Story Tickets (Idempotent)

Create JIRA tickets for every task in `eligible_result.eligible` (which is either the
lazy-eligible subset or all tasks, depending on the mode chosen in Step 2b).

For each task ID in `eligible_result.eligible`, look up the full task from `task_map.tasks[task_id]`:

**Compute idempotency key:** `{spec.spec_id}-{spec.version}-{task_id}`

Example: `20260224-brand-false-oos-nudge-1.0-sdd.p1.db.1`

Build the description by appending code pointers to the task description (if any exist):

```text
{task.description}

Code pointers:
- [{code_pointer.action}] {code_pointer.target}{" — " + code_pointer.note if note is set}
```

If `task.code_pointers` is empty or null, omit the "Code pointers:" section entirely.

```text
jira:create_jira_issue({
  issuetype: "Task",
  summary: "{task.title}",
  description: "{constructed description above}",
  priority: "{task.priority}",
  labels: ["sdd-apply", "spec-{spec.spec_id}"],
  parentIssueKey: "{epic_key}",
  assigneeEmail: "{git config user.email}",
  idempotenceKey: "{idempotency_key}"
})
```

**Priority values:** pass `task.priority` directly (`"P0"`, `"P1"`, or `"P2"`).

- **`issueAlreadyExists: true`** → log: "Reusing existing ticket {issueKey} for {task_id}"
- **`issueAlreadyExists: false`** → new ticket created

Use `issueKey` and `issueUrl` returned by the tool. Show progress:

```text
Creating JIRA tickets... [3/5 eligible] sdd.p1.be.2 → FD-1247  ({eligible_result.counts.deferred} deferred)
```

---

## Step 4: Save execution-state.json

After JIRA tickets are created for eligible tasks, write the JIRA assignments to a
temporary file. Only eligible tasks that received tickets will have entries here;
deferred tasks will have `jira_key: null` in the execution state.

```json
{
  "sdd.p1.db.1": {
    "jira_key": "FD-1234",
    "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1234"
  }
}
```

Then run the script:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/create-initial-execution-state.py \
  --spec-dir .specs/{spec.spec_id} \
  --assignments assignments.json
```

The script reads the skeleton (from Step 2), re-reads `tasks.md` for task metadata, merges
in the JIRA assignments, validates against `state-schema.json`, and writes back
`execution-state.json`. Tasks not in the assignments file get `jira_key: null` — this is
expected for deferred tasks whose tickets will be created on future resume runs.

- **Exit 0:** `✅ Updated .specs/{spec.spec_id}/execution-state.json` → proceed
- **Exit 1:** surface error verbatim → **STOP**

The resulting `execution-state.json` has all tasks at `status: "pending"`. See `state-schema.json` for the full schema.

---

## Step 5: Compute and Show Ready Tasks

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-ready-tasks.py --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `ready_result`
- **Exit 1:** surface error verbatim → **STOP**

Show ready tasks from `ready_result.ready` (already sorted P0 → P1 → P2):

```text
✅ Setup complete — {eligible_result.counts.eligible} JIRA tickets created in FD (Epic: {epic_key})
   Mode: {ticket_creation_mode}
   {eligible_result.counts.deferred} tasks deferred (tickets created when dependencies clear)

📋 Ready to dispatch ({ready_result.counts.ready} tasks):
  [P0] sdd.p1.db.1  · Create false_oos_product_option_exclusion table  → FD-1234
  [P0] sdd.p1.be.1  · Add FALSE_OOS_NUDGE feature flag                 → FD-1235
  [P1] sdd.p1.be.2  · Add service layer for nudge logic                → FD-1236

⏳ Blocked ({ready_result.counts.blocked} tasks waiting on dependencies)
```

---

## Step 6: Ask How Many Tasks to Dispatch

```yaml
question: "How many ready tasks would you like to dispatch to Samurai?"
header: "Dispatch"
multiSelect: false
options:
  - label: "Dispatch all {M} ready tasks (Recommended)"
    description: "Start all tasks that have no blocking dependencies in parallel"
  - label: "Dispatch top 3 (P0 tasks only)"
    description: "Start only the highest-priority tasks, review before dispatching more"
  - label: "Dispatch top 5"
    description: "Start the 5 highest-priority ready tasks"
  - label: "Choose manually"
    description: "I'll tell you exactly which tasks to dispatch"
```

If user chooses "Choose manually" → ask: "Which task IDs should I dispatch? (e.g., sdd.p1.db.1, sdd.p1.be.1)"

---

## Step 7: Dispatch Tasks to Samurai

For each selected task, look up full task details from `task_map.tasks[task_id]` (which
contains `description` and `code_pointers` from `tasks.md`). Then construct the prompt
and call:

```text
samurai:assign_work_to_samurai({
  prompt:        "{constructed prompt — see below}",
  repo:          "{task.repo}",
  assigneeEmail: "{git config user.email}",
  requestType:   "PR_OPS",
  planning:      "AUTO_EXECUTE",
  simplify:      true,
  refine:        true
})
```

**`repo`** is the short repository name from `ready_result.ready[i].repo` (e.g. `"backend"`,
`"frontend"`, `"ios"`, `"android"`). It must be one of the repos supported by Samurai.

**Do NOT set `idempotenceKey`** — it is reserved for automated CRON/scheduled systems and
must not be used for human-driven invocations like this.

**Prompt construction** — combine the task fields into a focused prompt without extrapolating:

```text
{task_map.tasks[task_id].title}

{task_map.tasks[task_id].description}

JIRA ticket: {task.jira_key} ({task.jira_ticket_url})

Code pointers:
- [{code_pointer.action}] {code_pointer.target}{" — " + code_pointer.note if note is set}

GitHub label: apply the label "sdd-apply" to the PR you create.
```

**Response:** the tool returns `task.request_token` and `url`.
Store `task.request_token` as `samurai_request_token` in `execution-state.json`.

After dispatching, comment on the JIRA ticket:

```text
jira:comment_on_jira_issue({
  issueKey: "{task.jira_key}",
  comment:  "Dispatched to Samurai — {url}\nSession: {task.request_token}\nDispatched via /spec-apply on {datetime}"
})
```

---

## Step 8: Update State and Report

Build an updates file from the dispatch results collected in Step 7:

```json
{
  "sdd.p1.db.1": {
    "status": "in_progress",
    "samurai_request_token": "req-abc123",
    "dispatched_at": "2026-03-02T00:05:00Z"
  },
  "sdd.p1.be.1": {
    "status": "in_progress",
    "samurai_request_token": "req-abc124",
    "dispatched_at": "2026-03-02T00:05:00Z"
  }
}
```

Then run the script:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/update-state.py \
  --state-file .specs/{spec.spec_id}/execution-state.json \
  --updates updates.json
```

- **Exit 0:** `✅ Updated ...` → proceed to report
- **Exit 1:** surface error verbatim → **STOP**

`last_synced_at` is refreshed automatically by the script.

**Report:**

```text
🚀 Dispatched {dispatched_N} tasks to Samurai

In progress:
  [P0] sdd.p1.db.1  · Create exclusion table      → FD-1234  ({samurai_url})
  [P0] sdd.p1.be.1  · Add feature flag            → FD-1235  ({samurai_url})

⏳ Waiting ({ready_result.counts.blocked} tasks blocked by dependencies)

Run /spec-apply again to check progress and dispatch more tasks.
```
