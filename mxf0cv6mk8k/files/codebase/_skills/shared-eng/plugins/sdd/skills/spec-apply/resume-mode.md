# Spec Apply — Resume Mode (Subsequent Runs)

Entered when `.specs/{spec.spec_id}/execution-state.json` already exists.

**Inputs from Steps 0–3:**

| Variable   | Source                                       | Key fields                                                                                                            |
| ---------- | -------------------------------------------- | --------------------------------------------------------------------------------------------------------------------- |
| `spec`     | `${CLAUDE_SKILL_DIR}/scripts/parse-spec.py`  | `spec_id`, `version`, `name`, `description`, `jira_key`, `jira_epic_url`                                              |
| `task_map` | `${CLAUDE_SKILL_DIR}/scripts/parse-tasks.py` | `tasks`, `total_tasks`, `phase_count` — available for future use; execution state is driven by `execution-state.json` |

---

## Step 1: Load State

Read `.specs/{spec.spec_id}/execution-state.json`. Validate it is parseable JSON.

**If corrupt or unreadable:**

```text
❌ execution-state.json is corrupt or unreadable.
Check the file manually or delete it to restart from init mode.
```

→ **STOP**

---

## Superseded tasks (`status: "cancelled"` with `replaced_by` set)

Tasks marked `cancelled` by `/spec-plan-update` with a non-null `replaced_by` are **terminal** and superseded: they are excluded from ready-task computation, never dispatched, and kept only for audit (`replaced_by` points at the successor task). Resume mode does not sync them from JIRA beyond any incidental comments.

---

## Step 2: Sync JIRA Status

### 2a — Get in-progress tasks

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/get-in-progress-tasks.py --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `sync_result`
- **Exit 1:** surface error verbatim → **STOP**

**If `sync_result.count == 0`:** skip to Step 3 (nothing to sync).

### 2b — Fetch JIRA status for each task

For each task in `sync_result.in_progress`, fetch current JIRA status:

```text
jira:fetch_jira_issue({ issueKey: "{task.jira_key}" })
```

Show progress: `Syncing JIRA... [{i}/{sync_result.count}] {task.task_id} ({task.jira_key})`

**Status mapping:**

| JIRA Status  | Local Status | Action                                     |
| ------------ | ------------ | ------------------------------------------ |
| Done         | completed    | Set `completed_at: now`                    |
| In Progress  | in_progress  | Check linked PRs — see PR resolution below |
| Open / To Do | in_progress  | No change (already dispatched)             |
| Won't Do     | failed       | Log warning                                |

### 2c — PR resolution (JIRA "In Progress" only)

When JIRA status is **"In Progress"**, inspect the linked pull requests returned by
`fetch_jira_issue`. Apply the first matching rule:

| PR state(s)                            | Local task → | JIRA action       | State patch                                                               |
| -------------------------------------- | ------------ | ----------------- | ------------------------------------------------------------------------- |
| No PRs linked                          | in_progress  | None              | No change                                                                 |
| All PRs merged                         | completed    | Transition → Done | `status: "completed"`, `completed_at: now`                                |
| Any PR still open                      | in_progress  | None              | No change                                                                 |
| All PRs closed (not merged), none open | pending      | Transition → Open | `status: "pending"`, `samurai_request_token: null`, `dispatched_at: null` |

**"Closed without merging"** means the PR was closed but not merged (e.g. abandoned or
replaced by a new PR). Setting the task back to `pending` allows `compute-ready-tasks.py`
to surface it as "ready" again on the next run so it can be re-dispatched.

**JIRA transitions:**

```text
# Mark Done (all PRs merged):
jira:update_jira_issue({ issueKey: "{task.jira_key}", status: "Done" })

# Move back to Open (all PRs closed without merging):
jira:update_jira_issue({ issueKey: "{task.jira_key}", status: "Open" })
```

**If JIRA is unavailable** (API error on any task): warn and proceed with local state:

```text
⚠️ JIRA sync failed for {N} tasks (API unavailable). Using cached local state.
Progress may be stale.
```

Collect all status changes into a sync updates dict. If no tasks changed status, use an empty object `{}`.

### 2d — Retro trigger (newly completed tasks)

If any task transitioned to `completed` during this sync cycle (Step 2b/2c), run retro mode to capture deviations between the original task plan and the final merged PR.

Retro mode is **non-blocking**: if `gh` fails or PR data cannot be fetched, warn and continue.

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/get-retro-eligible-tasks.py \
  --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `retro_result`
- **Exit 1:** warn and continue (do not block resume)

If `retro_result.count > 0`: proceed to `retro-mode.md`.

---

## Step 3: Save Updated State

Write the JIRA sync results to a temporary file, then run:

```json
{
  "sdd.p1.db.1": {
    "status": "completed",
    "completed_at": "2026-03-03T10:00:00Z"
  },
  "sdd.p1.be.3": {
    "status": "failed"
  },
  "sdd.p1.fe.1": {
    "status": "pending",
    "samurai_request_token": null,
    "dispatched_at": null
  }
}
```

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/update-state.py \
  --state-file .specs/{spec.spec_id}/execution-state.json \
  --updates sync-updates.json
```

- **Exit 0:** `✅ Updated ...` → proceed (also refreshes `last_synced_at`)
- **Exit 1:** surface error verbatim → **STOP**

If no tasks changed status, still run the script with an empty updates file `{}` to refresh `last_synced_at`.

---

## Step 3b: Create JIRA Tickets for Newly Eligible Tasks

After syncing JIRA status, some tasks may have completed — unlocking deferred tasks
that previously had 2+ unsatisfied dependencies. The stored `ticket_creation_mode`
determines how eligibility is computed.

Read `ticket_creation_mode` from the loaded state (default `"lazy"` if absent for
backward compatibility with older state files).

```bash
# If ticket_creation_mode is "eager":
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-jira-eligible-tasks.py \
  --state-file .specs/{spec.spec_id}/execution-state.json --all

# If ticket_creation_mode is "lazy" (or absent):
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-jira-eligible-tasks.py \
  --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `eligible_result`
- **Exit 1:** surface error verbatim → **STOP**

**If `eligible_result.counts.eligible == 0`:** no new tickets needed — skip to Step 4.
When eager mode was used during init, all tasks already have `jira_key` set, so this
step is typically a no-op.

**Override:** If the user explicitly asks to switch ticket creation modes (e.g. "switch
to eager" or "create all remaining tickets now"), update `ticket_creation_mode` in
`execution-state.json` via `update-state.py` before running the eligibility computation:

```json
{ "ticket_creation_mode": "eager" }
```

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/update-state.py \
  --state-file .specs/{spec.spec_id}/execution-state.json \
  --updates mode-override.json
```

**If `eligible_result.eligible` is non-empty:** create JIRA Story tickets for each,
using the same format as Init Mode Step 3b:

```text
jira:create_jira_issue({
  issuetype: "Task",
  summary: "{task.title}",
  description: "{task description + code pointers}",
  priority: "{task.priority}",
  labels: ["sdd-apply", "spec-{spec.spec_id}"],
  parentIssueKey: "{state.jira_epic_key}",
  assigneeEmail: "{git config user.email}",
  idempotenceKey: "{spec.spec_id}-{spec.version}-{task_id}"
})
```

Task details (`title`, `description`, `code_pointers`, `priority`) come from
`task_map.tasks[task_id]` (parsed in Step 0).

After creating each ticket, collect the assignments and update execution state:

```json
{
  "sdd.p1.fe.1": {
    "jira_key": "FD-1250",
    "jira_ticket_url": "https://fairewholesale.atlassian.net/browse/FD-1250"
  }
}
```

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/update-state.py \
  --state-file .specs/{spec.spec_id}/execution-state.json \
  --updates new-ticket-updates.json
```

Show progress:

```text
🎫 Created {N} new JIRA tickets for newly eligible tasks ({eligible_result.counts.deferred} still deferred)
```

---

## Step 4: Print Progress Report

```text
📊 Progress: {spec.spec_id} (synced: just now)

✅ Completed:   {C} tasks
🔄 In progress: {I} tasks
🟡 Ready:       {R} tasks
⏳ Blocked:     {B} tasks (waiting on dependencies)
❌ Failed:      {F} tasks
```

If any tasks have `status: "failed"`:

```text
❌ Failed tasks:
  sdd.p1.be.3 · Add nudge service  → FD-1238
  (Check JIRA for details; fix and re-dispatch manually or via /spec-apply)
```

---

## Step 5: Handle Ready Tasks

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/compute-ready-tasks.py --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `ready_result`
- **Exit 1:** surface error verbatim → **STOP**

**If `ready_result.all_complete` is true:** proceed to Step 6.

**If `ready_result.counts.ready == 0` and `ready_result.counts.in_progress > 0`:**

```text
⏳ Waiting for {ready_result.counts.in_progress} in-progress tasks to complete.
Run /spec-apply again once JIRA tickets are marked Done.
```

→ **EXIT**

**If `ready_result.ready` is non-empty:** show list (same format as Init Mode Step 5,
using `ready_result.ready` and `ready_result.counts`) and ask how many to dispatch
(same as Init Mode Steps 6–8).

---

## Step 6: All Complete

**If all tasks have `status: "completed"`:**

```text
🎉 All tasks complete! Spec {spec.spec_id} is fully implemented.

✅ Completed: {N} tasks
⏱  Duration:  {first_dispatched_at} → {last_completed_at}

📋 JIRA Epic: {epic_key}

Next steps (Analyze phase):
  - Review metrics vs PRD success criteria
  - Run /spec-validate to confirm artifact freshness
  - Archive spec or link post-launch findings in edd.md
```

→ **EXIT**
