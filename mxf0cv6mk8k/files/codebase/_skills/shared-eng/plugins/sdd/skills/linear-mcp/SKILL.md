---
name: linear-mcp
description: >-
  Shared reference for Linear MCP interaction patterns used by SDD skills that write to Linear
  (spec-linear-sync today; the planned Implementation publisher will share it too). Read this
  before any Linear MCP write in SDD. Not a user-facing command — other skills say "Read the
  linear-mcp skill" rather than invoking it directly.
allowed-tools:
  - Read
  - mcp__linear__list_teams
  - mcp__linear__get_project
  - mcp__linear__list_projects
  - mcp__linear__save_project
  - mcp__linear__list_milestones
  - mcp__linear__save_milestone
  - mcp__linear__save_issue
  - mcp__linear__get_issue
  - mcp__linear__list_issues
  - mcp__linear__list_issue_labels
user-invocable: false
metadata:
  product_area: AI_PLATFORM
  id: 6bb5a387-4c49-4922-a031-c099d0c59acb
  version: 1
---

# Linear MCP — Shared Reference

**Purpose:** One source of truth for how SDD skills talk to the Linear MCP, so `spec-linear-sync`
and future publishers (the code-task DAG / Implementation publisher) never drift into
inconsistent idempotency, label, or issue-relation behavior. This skill has no steps of its own
— callers keep their own algorithm and defer to the references here for the mechanics below.

**Read before any Linear MCP write in SDD:**

- [`references/patterns.md`](references/patterns.md) — the MCP-availability probe and hard stop,
  resolve/create idempotency for teams/projects/milestones/issues, `labels` replace semantics,
  `parentId` vs `blocks`/`blockedBy`, and the create/reuse pattern backed by a local state file
  with a title-lookup fallback.
- [`references/orca-task-labels.md`](references/orca-task-labels.md) — the `task:*` label
  taxonomy, why it is resolve-only, and how to fail (not guess or create) on a missing or
  ambiguous label.

## When to Use

Any SDD skill that is about to call a Linear MCP write tool (`save_project`, `save_milestone`,
`save_issue`, `save_document`, or similar) reads this skill first, then applies its own
domain-specific algorithm (which project/issue/label to resolve, in what order, with what
questions to the user) on top of the shared mechanics.

## Non-goals

- No skill-specific business logic (gate sequencing, doc paths, project naming) — that stays in
  the calling skill.
- No label creation, ever — see `references/orca-task-labels.md`.
