# Parser Contract

tasks.md is parsed with **regex, not a markdown parser**.
Wrong format = silently dropped tasks or groups. These patterns are non-negotiable.

---

## Front-matter

Must be the very first thing in the file:

```yaml
---
last_modified_at: "2026-02-24T12:00:00Z"
references:
  - prd.md
  - frd.md
  - edd.md
---
```

`spec_id` and `feature` are not in front-matter — they live in the sibling `spec.json` (created by `/spec-init`). Scripts read them from there.

Quote `last_modified_at` (contains `:`). Quote any value containing `{`, `[`, `:`.

---

## Heading hierarchy

| Level  | Pattern                    | Example                                               |
| ------ | -------------------------- | ----------------------------------------------------- |
| `##`   | `## Phase {N}: {Name}`     | `## Phase 1: Core Implementation`                     |
| `###`  | `### Group: {ID} — {Name}` | `### Group: DB — Database Migrations`                 |
| `####` | `#### Task {ID}: {Title}`  | `#### Task sdd.p1.db.1: Create brand_false_oos table` |

**Critical characters:**

- Phase: literal `:` + space between number and name
- Group: em-dash `—` (U+2014), not hyphen `-` or en-dash `–`
- Task: literal `:` + space between ID and title
- Group ID: `\w+` only — alphanumeric + underscore, no hyphens (`WEB_API` ✅, `WEB-API` ❌)
- Task ID: `[\w.-]+` — alphanumeric + underscore + dot + hyphen (`sdd.p1.db.1` ✅). **Validator enforces** `^sdd\.p\d+\.[a-z][a-z0-9_]*\.\d+$`.

---

## Task table

Must follow the task `####` heading. Field names are matched case-insensitively but must be exact:

```markdown
| Field           | Value                            |
| --------------- | -------------------------------- |
| Priority        | P0                               |
| Repo            | git@github.com:Faire/backend.git |
| Deployment unit | catalogs                         |
| Depends on      | sdd.p1.db.1, sdd.p1.be.1         |
| Implements FRD  | FR-001, FR-002                   |
| Implements EDD  | Data Model                       |
```

- `Depends on` with no deps: `_(none)_`
- `Priority`: exactly `P0`, `P1`, or `P2`
- `Repo`: full git SSH URL
- `Deployment unit`: the independently deployed service this task belongs to.
  - Backend: top-level service directory, e.g. `catalogs`, `shop-integration`
  - Frontend: `app:*` tag value from `project.json`, e.g. `brand-portal`, `retailer`
  - Frontend shared lib: `shared-lib` (no independent deploy, never triggers merge gate)
  - Platform-configs: `infra`

**Cross-unit dependency rule (agent behaviour):**
If task B `depends_on` task A and `B.deployment_unit ≠ A.deployment_unit`:

1. Verify A's PR is merged before opening B's PR
2. Add `⚠️ Cross-unit dependency: depends on [{A}] from [{A.deployment_unit}]` to PR description
3. If B is an app service (not `infra`/`shared-lib`) → gate B's new code behind the feature's existing `FeatureToggleSetting` (default=false)

Valid `Condition` values (BF bridge only):

| Value                          | Meaning                                                 |
| ------------------------------ | ------------------------------------------------------- |
| `_(none)_`                     | No runtime gate                                         |
| `backfill-complete: {task_id}` | Backfila job for the referenced task must have finished |

---

## Bridge group IDs

Bridge tasks use reserved group IDs. The parser recognises these and applies special validation rules:

| Group ID     | Bridge type            | Repo           |
| ------------ | ---------------------- | -------------- |
| `WEB_API`    | Codegen sync (BE → FE) | `frontend.git` |
| `BF`         | Backfila backfill job  | `backend.git`  |
| `RPC_CONFIG` | RPC client wiring      | `backend.git`  |

Rules:

- `WEB_API` tasks are exempt from code-pointer requirements (they `CALL` scripts, not file paths).
- `BF`, `RPC_CONFIG` tasks **must** have at least one `CREATE` or `MODIFY` code pointer.
- `Condition` is **required** on `BF` tasks; optional on others.

---

## Code pointers

Must follow `**Code pointers:**` (bold, colon inside). Each line:

```text
- `ACTION` — `target/path/or/identifier` — optional note
```

- Action wrapped in backticks: `` `CREATE` ``, `` `MODIFY` ``, `` `CALL` ``, `` `QUERY` ``, `` `PATTERN` ``, `` `TEST` ``
- Em-dash `—` separating action from target
- Target in backticks (optional but recommended)
- Second em-dash `—` before note (omit if no note)

```markdown
**Code pointers:**

- `CREATE` — `catalogs/src/main/kotlin/com/faire/catalogs/FalseOosService.kt`
- `PATTERN` — `catalogs/src/main/kotlin/com/faire/catalogs/InventoryService.kt` — follow for service structure
- `TEST` — `catalogs/src/test/kotlin/com/faire/catalogs/FalseOosServiceTest.kt`
```

---

## Description

Must follow `**Description:**` (bold, colon inside). Everything until `---` or end of task block:

```markdown
**Description:**

Create the `brand_false_oos_settings` table...

Acceptance criteria:

- AC1: GIVEN ... WHEN ... THEN ...
- AC2: GIVEN ... WHEN ... THEN ...

Definition of done:

- Migration runs cleanly on local dev

Scope boundaries:

- Does NOT seed data (sdd.p1.be.1 handles that)
- Does NOT add application model (sdd.p1.be.2 handles that)
```

---

## Group implements line

Must be `**Implements:**` (bold, colon inside) on its own line immediately after the group heading:

```markdown
### Group: BE — Backend Services

**Implements:** FR-002, FR-003
```

---

## Summary block

Must follow `## Summary` heading:

```markdown
## Summary

- **Total groups:** 3
- **Total tasks:** 7
- **Phases:** 1 — single phase
```

Counts must match actual content — validator checks this.

---

## Common mistakes that silently break parsing

| Wrong                                    | Right                                 |
| ---------------------------------------- | ------------------------------------- |
| `### Group: DB - Database`               | `### Group: DB — Database`            |
| `#### Task sdd.p1.db.1 - Create table`   | `#### Task sdd.p1.db.1: Create table` |
| `- CREATE: path/to/file`                 | `` - `CREATE` — `path/to/file` ``     |
| `**Description**:`                       | `**Description:**`                    |
| `**Code pointers**:`                     | `**Code pointers:**`                  |
| `**Implements**:`                        | `**Implements:**`                     |
| `\| Priority \| P0 \|` with extra spaces | Fine — parser strips whitespace       |
| `Depends on: none`                       | `\| Depends on \| _(none)_ \|`        |
