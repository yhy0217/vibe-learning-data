---
name: linear-mcp
description: >-
  Shared Linear MCP reference for Builder idea filing and project bootstrap — availability,
  idempotency, label semantics, and Amplified project automation. Not user-facing.
allowed-tools:
  - Read
  - mcp__linear__list_teams
  - mcp__linear__get_project
  - mcp__linear__list_projects
  - mcp__linear__save_project
  - mcp__linear__list_project_labels
  - mcp__linear__save_issue
  - mcp__linear__get_issue
  - mcp__linear__list_issues
  - mcp__linear__list_issue_labels
  - mcp__linear__list_issue_statuses
  - mcp__linear__save_comment
  - mcp__linear__list_comments
  - mcp__linear__save_document
  - mcp__linear__list_documents
  - mcp__linear__list_users
  - mcp__linear__get_user
user-invocable: false
metadata:
  product_area: AI_PLATFORM
  id: 6bb5a387-4c49-4922-a031-c099d0c59acb
  version: 6
---

# Linear MCP — Shared Reference

**Purpose:** One source of truth for how `/idea` and `/groom-ideas` talk to the Linear MCP.
This skill has no steps of its own.

Linear is the system of record for the whole lifecycle. For _what_ the entities mean — tiers,
checkpoints, statuses, the label taxonomy — read the `amplified-os` skill. This skill covers
only _how_ to talk to the API.

**Read before any Linear MCP write in Builder:**

- [`references/patterns.md`](references/patterns.md) — the MCP-availability probe and hard
  stop, resolve/create idempotency, `labels` replace semantics, `parentId` vs
  `blocks`/`blockedBy`, status transitions, and current-user / reviewer resolution with
  `@displayName` mentions.
- [`references/amplified-projects.md`](references/amplified-projects.md) — create Amplified
  projects (label IDs, Autobot poll, `spec-meta` document)

## When to Use

Any Builder skill that is about to call a Linear MCP write tool (`save_project`, `save_issue`,
`save_comment`, `save_document`) reads this skill first, then applies its own
domain-specific algorithm on top of the shared mechanics.

## Non-goals

- No skill-specific business logic — that stays in the calling skill.
- No lifecycle semantics — that is the `amplified-os` skill.
- No label creation — see [`references/patterns.md`](references/patterns.md) (`labels` replace
  semantics).
