---
name: amplified-os
description: >-
  Shared reference for the Builder idea and grooming skills — complexity tiers, project
  types, ownership resolution, and Linear status/label vocabulary. Not a user-facing command.
allowed-tools:
  - Read
user-invocable: false
metadata:
  product_area: AI_PLATFORM
  id: 8f2c41d6-7b03-4e19-9a55-2d6e8c1f4b70
  version: 2
---

# Amplified Product Development OS — Shared Reference

**Purpose:** Index for the tier, project type, ownership, and Linear conventions used by
`/idea` and `/groom-ideas`. This skill has no steps of its own.

**Upstream:** [Amplified Product Development
OS](https://app.notion.com/p/faire/Amplified-Product-Development-OS-3812efb5c25a81bcb373f9e80afe6142)
and [Linear at Faire: Workspace
Guidelines](https://app.notion.com/p/3632efb5c25a81e2948fe24a50c4b149). When those docs and
these references disagree, Notion wins — update this skill rather than diverging locally.

Every project gets a **complexity tier** and a **project type** when `/groom-ideas` Accepts
an Idea. Linear is the system of record: project labels are authoritative; the closed Idea is
linked as a project resource with a closing comment.

## References

- [`references/tiers.md`](references/tiers.md) — what a tier measures, Tier 1/2/3 signals, how
  to propose, re-tiering, Learning XPs, decision rights
- [`references/project-types.md`](references/project-types.md) — Feature / Quality / KTLO /
  Foundational / Ongoing; how to propose; decision rights (not issue `Type`)
- [`references/people-and-ownership.md`](references/people-and-ownership.md) — Snowflake worker
  lookup + Notion sources for Project DRI, Design Review DRI, pod / pillar leads, Surface SMEs
- [`references/linear-conventions.md`](references/linear-conventions.md) — statuses, label
  taxonomy, cross-pod projects

## Non-goals

- No skill-specific algorithm — that stays in the calling skill.
- No Linear MCP mechanics — see the `linear-mcp` skill.
