# Linear MCP — Interaction Patterns

**Parent skill:** [`../SKILL.md`](../SKILL.md) — read that first for when this reference applies.

---

## Probe: verify the Linear MCP is available

Before any read or write, call `mcp__linear__list_teams` with no filters (or a minimal query).

- **Succeeds** (even with zero results) → MCP is available. Continue.
- **Fails / tool not found** → this is an MCP-unavailable blocker. Report it to the user in the
  calling skill's own words (name the calling skill, e.g. "planning sync requires Linear MCP
  write access") and **STOP**. Do not fall back to HTTP calls — an unavailable MCP is a hard
  stop for every SDD skill that touches Linear, not something to route around silently.

## Resolve/create idempotency (teams, projects, milestones, issues)

Every entity a skill might need in Linear (project, milestone, issue) follows the same shape:

1. **Check a local cache first**, if the calling skill maintains one (e.g. a `sync_state` /
   state file persisted under `.local/`). A populated cache entry means "already exists, do not
   recreate it" — use it directly.
2. **If the cache is empty or absent, check Linear itself** before creating anything:
   - Projects: `mcp__linear__get_project` (by slug/id) or `mcp__linear__list_projects`.
   - Milestones: `mcp__linear__list_milestones` for the project, matched by exact name.
   - Issues: `mcp__linear__list_issues` filtered to the project and an exact title match. This
     title-lookup fallback is what makes a crashed-and-resumed run safe even when there was no
     local state file to persist to — the calling skill would otherwise mint duplicate issues on
     every re-run.
3. **Only create if neither the cache nor Linear itself has it** (`save_project`,
   `save_milestone`, `save_issue`).
4. **Persist whatever was found or created** back into the calling skill's own state file (if it
   has one) immediately, so the next run's step 1 finds it. Never a partial/appending write —
   re-read, merge, write the whole file back, so a run that dies partway through still leaves
   valid JSON for the next resume to load.

This is a mechanical pattern, not a policy on _what_ to name things or _when_ to ask the user —
that stays in the calling skill.

## `labels` — replace semantics

`mcp__linear__save_project` and `mcp__linear__save_issue` both accept a `labels` param that
**replaces the full label set** on that entity — it is not additive/patch semantics.

- **Omit `labels` entirely** (do not pass an empty array or a partial list) whenever a skill is
  not deliberately managing labels on that entity. Passing anything — even `[]` — would strip
  existing labels.
- **Pass the full, resolved set** of label IDs only when the calling skill is intentionally
  setting labels (e.g. the `task:*` taxonomy per `references/orca-task-labels.md`). Never a
  partial list assembled by appending to what you assume is already there — always resolve the
  complete target set first.
- **Never call a label-creation tool** (e.g. `create_issue_label`) from any SDD skill. If a label
  is genuinely missing, that is a manual, out-of-band team decision, not something a skill
  automates. See `references/orca-task-labels.md` for the resolve-only rule this backs.

## `parentId` vs `blocks` / `blockedBy`

`save_issue` supports two different kinds of issue relations — do not conflate them:

- **`parentId`** — a parent/child (subtask) relationship. Use this for gate-style subtasks (e.g.
  an `Approve {DOC}` subtask under a `Draft {DOC}` parent) where the child is scoped work under
  the parent, not a scheduling dependency.
- **`blocks` / `blockedBy`** — a DAG edge between otherwise-independent issues, used by the
  code-task publisher flow to sequence `task:*` issues. Do not set these for a plain subtask
  relationship, and do not use `parentId` where the real relationship is a scheduling dependency
  between peers.

## Hard stop on MCP unavailable

Once the probe above fails, or any subsequent write call fails with an error indicating the MCP
itself (not just a single bad request) is unreachable, the calling skill stops the entire flow —
it does not silently skip the Linear step and continue with everything else. Surface the
underlying error verbatim to the user alongside the calling skill's own stop message.
