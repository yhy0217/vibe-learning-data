---
name: snowflake-mcp
description: >-
  Shared reference for the snowflake-oauth MCP in Builder — the availability probe and hard stop,
  the Workday worker lookup query that resolves a person to their team, pod, pillar, and
  manager, and how to read the result. Read this before resolving any person (submitter,
  Project DRI, reviewer) in Builder. Not a user-facing command — other skills say "read the
  snowflake-mcp skill" rather than invoking it directly.
allowed-tools:
  - Read
  - mcp__snowflake-oauth__sql_exec_tool
user-invocable: false
metadata:
  product_area: AI_PLATFORM
  id: 2b7a68c4-c49f-48f2-83cc-ccdac291a8be
  version: 3
---

# Snowflake MCP — Shared Reference

**Purpose:** One source of truth for how Builder skills resolve a **person** to their team.
Workday (via Snowflake) is authoritative for org data — team, pod assignments, pillar,
department, manager. Notion stays authoritative for **surface ownership** and for the pod
**roles** Builder fills (PM, Designer, EM, Tech Lead) — see
[`../amplified-os/references/people-and-ownership.md`](../amplified-os/references/people-and-ownership.md),
which sequences the two sources.

This skill has no steps of its own: callers keep their own algorithm and defer here for the
mechanics.

---

## Probe: verify the Snowflake MCP is available

Before the first person lookup in a run, confirm the `snowflake-oauth` MCP server exposes
`sql_exec_tool` (`mcp__snowflake-oauth__sql_exec_tool` in Claude Code and Cursor).

- **Tool present** — run the worker lookup below. Continue.
- **Tool missing, or the call fails with a connection / auth error** — this is an
  MCP-unavailable blocker. **STOP** the calling skill in its own words (e.g. "/idea needs
  Snowflake to resolve your team"), print the message below verbatim, and surface the
  underlying error. Do not fall back to guessing the person's team from Notion search, chat
  memory, or a Linear team name.

A first call may trigger an interactive browser OAuth flow — that is expected, not a failure.
Retry once after the user authenticates.

**Message to show the user:**

```text
Builder resolves your team from Workday data in Snowflake, and the Snowflake MCP is not
connected. Run /mcp, authenticate the Snowflake server if it shows "needs authentication",
then re-run.
```

## Worker lookup

**Match on name, never on email.** `EMAIL_WORK`, `LAST_NAME`, `LEGAL_FIRST_NAME`,
`PREFERRED_FIRST_NAME`, `MANAGER`, and `MANAGER_EMAIL` are behind a masking policy for the role
Builder queries with: every row returns the literal string `**MASKED**`, so
`WHERE EMAIL_WORK = '...'` matches nothing and looks identical to "this person does not exist".
`WORKER` (the full display name, `First Last`) is readable and is the only usable match key.

`ANALYTICS.WORKDAY_SNAPSHOTS.HEADCOUNT_PLANNING_WORKER_DATA` is a daily snapshot table; the
`QUALIFY` clause keeps only the latest row per employee. Run it through `sql_exec_tool`:

```sql
SELECT
  WORKER,
  TEAM,
  POD_ASSIGNMENT_1,
  POD_ASSIGNMENT_2,
  POD_ASSIGNMENT_3,
  PILLAR,
  DEPARTMENT,
  ORGANIZATION,
  JOB_LEVEL,
  LOCATION,
  WORKER_STATUS,
  ACTIVE_STATUS,
  DS
FROM ANALYTICS.WORKDAY_SNAPSHOTS.HEADCOUNT_PLANNING_WORKER_DATA
WHERE LOWER(WORKER) LIKE LOWER('%{{first_name}}%')
  AND LOWER(WORKER) LIKE LOWER('%{{last_name}}%')
QUALIFY ROW_NUMBER() OVER (PARTITION BY EMPLOYEE_ID ORDER BY DS DESC) = 1
```

**Filling the template:**

- Both `{{first_name}}` and `{{last_name}}` must be substituted. An unsubstituted placeholder
  leaves `LIKE LOWER('%%')`, which matches every employee at Faire.
- The name comes from the current Linear user (`mcp__linear__get_user` with `"me"`, see
  `../linear-mcp/references/patterns.md`) — `name` or `displayName`.
- **If all you have is an email**, infer the name from the local part: split
  `jane.doe@faire.com` on `.`, `_`, or `-` and use the first token as `{{first_name}}` and the
  last as `{{last_name}}`. A single-token local part (`jdoe@faire.com`) cannot be split — search
  on the whole token as `{{last_name}}`, drop the `{{first_name}}` line, and expect several rows.
- Matching is fuzzy and substring-based by design: a nickname in Linear (`Kate`) will not match
  a Workday `Katherine`. On zero rows, retry on the last name alone before giving up.
- Escape any single quote in a value by doubling it (`O'Brien` → `O''Brien`).

**Reading the result:**

| Rows      | What to do                                                                                                                                        |
| --------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| Exactly 1 | Use it. `POD_ASSIGNMENT_1..3` are the person's pods; `TEAM` is their broad org grouping.                                                          |
| Several   | Ask the user which person they are, showing `WORKER` / `TEAM` / `DEPARTMENT`. Never pick for them.                                                |
| Zero      | Retry on the last name alone; if still zero, ask the user for their full name as it appears in Workday (or which pod they sit on) — do not guess. |

Check `ACTIVE_STATUS` (`1` active, `0` not) and `WORKER_STATUS` (e.g. `Terminated`) before
naming someone as a DRI or reviewer: a terminated worker still appears in the latest snapshot
and must not be assigned work.

**Fields Builder uses:**

| Field                  | Used for                                                                  |
| ---------------------- | ------------------------------------------------------------------------- |
| `WORKER`               | Identity — match to a Linear user (`list_users`) and to the Notion roster |
| `TEAM`                 | Broad Workday org grouping (`Engineering`, `Design`) — context only       |
| `POD_ASSIGNMENT_1..3`  | The specific team(s) a person works on — a person can be on more than one |
| `PILLAR`, `DEPARTMENT` | Pillar-level reviewers and escalation                                     |
| `ACTIVE_STATUS`        | Skip inactive workers when naming DRIs / reviewers                        |

`TEAM` is not the person's product team and does not map to a Linear team or a pod roster row:
it is the org-chart grouping the pods sit under. Anything that needs the team someone actually
works on — routing an idea, picking a backlog, naming a DRI — reads `POD_ASSIGNMENT_1..3`.

Escalation to a manager is not available here — `MANAGER` / `MANAGER_EMAIL` are masked. Use the
Notion Pod Roster's `EM` column, or ask the user.

Pod names in Workday can drift from the Notion Pod Roster naming (the same aliasing caveat as
`people-and-ownership.md`). Match on the current name first, then Former Pod Name; ask rather
than guessing on an unresolved mapping.

## Scope and privacy

- **Read-only.** Builder issues `SELECT` statements against this table only. Never `INSERT`,
  `UPDATE`, `CREATE`, or query other Workday tables from a Builder skill.
- Query only the people a run actually needs (the submitter, and candidates for a role being
  filled). Do not dump the roster.
- Put resolved **names** into Linear artifacts (issue descriptions, spec-meta). Do not paste
  compensation-adjacent, level, location, or manager-chain fields into a Linear document
  unless the user asks for them.
