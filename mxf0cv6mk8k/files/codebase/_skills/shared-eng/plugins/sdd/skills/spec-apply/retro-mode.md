# Spec Apply — Retro Mode (Post-merge Deviation Capture)

Run retro mode to **capture** what changed during PR iteration vs the original task plan, and persist a durable deviation record per task.

Retro mode is **capture-only**. It reads merged PRs, analyzes them against the original plan via a subagent, and writes `deviation_record`s to spec-local files. It **never** mutates `tasks.md`, JIRA tickets, or the Orca Plan.

This mode is **non-blocking**: failure to fetch PR data (or very large diffs) should warn and continue.

---

## Non-goals (deferred to `/spec-plan-update`)

Retro never:

- Edits `tasks.md` or regenerates the DAG.
- Edits JIRA ticket descriptions, comments, or statuses.
- Edits Orca Plans, TaskGroups, or task descriptions (via `orca task edit` or otherwise).
- Generates or pushes advisories onto downstream tasks.

All of the above is deferred to the future `/spec-plan-update` skill ([FD-336821](https://fairewholesale.atlassian.net/browse/FD-336821)). `/spec-plan-update` consumes the deviation records produced here as its primary input.

This also means retro coexists cleanly with Orca's native "agent notifies children on upstream merge" — retro is a _post-hoc audit_, Orca's native mechanism is a _runtime signal_; they operate at different layers.

---

## Inputs

Retro mode reads:

- `.specs/{spec.spec_id}/.local/spec-apply/handoff.json` — the **original task plan baseline**. This is a generic `spec-apply` artifact written by `parse-tasks.py` on every `/spec-apply` run (Samurai/JIRA and Orca both); not Samurai-specific state.
- **Task + PR discovery** — engine-specific:
  - **Samurai/JIRA flow**: `.specs/{spec.spec_id}/execution-state.json` (source of truth for completion + `pr_urls`).
  - **Orca flow**: the `orca` CLI (read-only).

---

## Step 1: Identify tasks needing retro

Retro eligibility: completed tasks with at least one PR URL and no prior deviation record. A single helper script normalizes this per engine so Step 2 onward is engine-agnostic.

### Samurai/JIRA flow

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/get-retro-eligible-tasks.py \
  --state-file .specs/{spec.spec_id}/execution-state.json
```

- **Exit 0:** read and store output as `retro_result`.
- **Exit 1:** surface error verbatim → **STOP**.

### Orca flow

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/get-orca-retro-eligible-tasks.py \
  --spec-dir .specs/{spec.spec_id}
```

This script shells out to `orca` CLI (read-only) to discover completed tasks and their PR URLs, then emits the same JSON shape as the Samurai helper.

- **Exit 0:** read and store output as `retro_result`.
- **Exit 1:** warn and continue (retro is non-blocking — Orca may be offline).

### Shared exit condition

If `retro_result.count == 0`: no work to do → **EXIT**.

Otherwise, `retro_result.eligible` is a list of `task_id`s to process in Step 2.

---

## Step 2: For each eligible task, fetch the final PR state

For each `task_id` in `retro_result.eligible`:

- Look up the task's `pr_urls` (from `execution-state.json` in Samurai flow, from the Orca helper's cached output in Orca flow).
- If multiple PR URLs, prefer the **merged** PR; otherwise the most recently updated.

Parse `repo` and `pull_number` from the PR URL:

`https://github.com/Faire/backend/pull/1001` → `repo=backend`, `pull_number=1001`.

### 2a — Fetch PR metadata + review discussion

```bash
gh pr view {pull_number} -R Faire/{repo} \
  --json title,body,state,mergedAt,files,reviews,comments,reviewDecision
```

### 2b — Fetch PR diff

```bash
gh pr diff {pull_number} -R Faire/{repo} \
  | python3 ${CLAUDE_SKILL_DIR}/scripts/truncate-text.py --max-bytes 50000
```

If `gh` fails for a PR, warn and skip that PR.

---

## Step 3: Load the original task plan

The original intent for task `task_id` lives in `handoff.json`:

```jsonc
// .specs/{spec.spec_id}/.local/spec-apply/handoff.json
{
  "tasks": {
    "sdd.p1.db.1": {
      "title": "...",
      "description": "...",
      "code_pointers": [{ "action": "CREATE", "target": "...", "note": null }],
      "depends_on": [],
      "repo": "git@github.com:Faire/backend.git",
    },
  },
}
```

Treat these as the **plan baseline**:

- Task title + description
- Code pointers (expected files / areas)
- Dependencies (what the task assumed was already in place)

---

## Step 4: Deviation analysis (dispatched to a subagent)

To contain hallucination blast radius, analyze each task's deviations in a **dedicated subagent** — the main agent never reads raw diffs directly and never sees more than one task at a time in its context.

Dispatch one subagent per `task_id` using the Task tool (`generalPurpose`, readonly).

### Subagent input

Build a context payload with only what the subagent needs:

```jsonc
{
  "task_id": "sdd.p1.db.1",
  "plan": <handoff.json task entry>,
  "pr": <gh pr view JSON>,
  "diff": <truncated diff text>
}
```

### Subagent output contract

The subagent MUST return a single JSON object conforming to this shape (no `advisories[]` — downstream-task guidance is deferred to `/spec-plan-update`):

```jsonc
{
  "analyzed_at": "2026-04-08T00:00:00Z",
  "summary": "1-3 sentence summary of the most important deviations",
  "categories": {
    "scope_changes": ["concrete plan vs actual deltas (files, APIs, behavior)"],
    "design_decisions": [
      "architectural/product decisions with short rationale",
    ],
    "new_context": ["discoveries/patterns that should guide later tasks"],
    "plan_gaps": [
      "assumptions that proved wrong; missing steps; ordering/deps changes",
    ],
  },
  "files_planned": ["expected files from code_pointers"],
  "files_actual": ["actual files changed in the merged PR"],
  "pr_url": "https://github.com/Faire/backend/pull/1001",
}
```

### Subagent prompt guidance

- Prefer concrete facts (files, symbols, behaviors) over opinions.
- If the PR introduced reusable helpers/APIs, call them out in `new_context`.
- If the PR removed or rewrote planned work, capture why (from review discussion when possible) in `design_decisions`.
- Return the JSON only; no prose.

Run subagents serially (or with a small concurrency cap) for predictable token usage. The main agent collects each returned JSON object into a `retro_updates` map keyed by `task_id`.

---

## Step 5: Persist retro results

Retro writes to **two engine-independent files** (plus an optional Samurai convenience mirror). Nothing is written back to Orca or JIRA.

### 5a — Authoritative cache (both engines)

Append/update the deviation records in the machine-readable cache:

`.specs/{spec.spec_id}/.local/spec-apply/deviation-records.json`

Keyed by `task_id`:

```json
{
  "sdd.p1.db.1": {
    "analyzed_at": "2026-04-08T00:00:00Z",
    "summary": "…",
    "categories": {
      "scope_changes": ["…"],
      "design_decisions": ["…"],
      "new_context": ["…"],
      "plan_gaps": ["…"]
    },
    "files_planned": ["…"],
    "files_actual": ["…"],
    "pr_url": "https://github.com/Faire/backend/pull/1001"
  }
}
```

This is the **authoritative source** that `/spec-plan-update` will consume later. It is engine-independent: same shape, same location, regardless of whether the spec was executed via Samurai or Orca.

### 5b — Human-readable log (both engines)

Append one section per retro-reviewed task to `.specs/{spec.spec_id}/deviations.md`:

```markdown
## {task_id} — {task_title}

**Analyzed:** {iso_datetime} | **PR:** {pr_url}

### Summary

{summary}

### Scope Changes

- ...

### Design Decisions

- ...

### New Context

- ...

### Plan Gaps

- ...
```

If the file does not exist, create it with `# Deviations Log — {spec.name}` as the first line.

### 5c — Samurai convenience mirror (Samurai flow only)

For the Samurai/JIRA flow, also mirror the deviation onto the task entry in `execution-state.json` so it's co-located with the task lifecycle. This is a convenience, not the authoritative source.

Write `retro-updates.json`:

```json
{
  "sdd.p1.db.1": {
    "deviation": {
      /* same payload as 5a */
    }
  }
}
```

Then apply:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/update-state.py \
  --state-file .specs/{spec.spec_id}/execution-state.json \
  --updates retro-updates.json
```

For the Orca flow, skip 5c entirely — Orca owns its own state and retro never writes to it.

---

## Step 6: Summarize and hand off to `/spec-plan-update`

Print a transition summary:

```text
● Retro complete. {N} tasks analyzed.
  Deviation records: .specs/{spec.spec_id}/.local/spec-apply/deviation-records.json
  Human log:         .specs/{spec.spec_id}/deviations.md

  Next: run /spec-plan-update [spec-name] — reconcile tasks.md, JIRA, and execution-state (Samurai/JIRA) or surgical Orca Plan mutations (Orca). See plugins/sdd/skills/spec-plan-update/SKILL.md.
```

### Samurai/JIRA flow

Continue with **Resume Mode** (`resume-mode.md`) — sync JIRA status, compute newly ready tasks, and offer dispatch.

### Orca flow

Exit cleanly. Orca manages its own execution; there's no "resume mode" on the SDD side.

---

## Summary of writes

| File                                                         | Engine       | Purpose                                                               |
| ------------------------------------------------------------ | ------------ | --------------------------------------------------------------------- |
| `.specs/{id}/.local/spec-apply/deviation-records.json`       | both         | Authoritative, machine-readable cache (input to `/spec-plan-update`). |
| `.specs/{id}/deviations.md`                                  | both         | Human-readable log, committed.                                        |
| `.specs/{id}/execution-state.json` (task entry `.deviation`) | Samurai only | Convenience mirror, co-located with task lifecycle.                   |

Retro writes to nothing else.
