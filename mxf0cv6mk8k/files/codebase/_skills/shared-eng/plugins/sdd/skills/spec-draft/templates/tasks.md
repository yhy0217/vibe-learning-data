---
last_modified_at: "{DATETIME}"
references:
  - prd.md
  - frd.md
  - edd.md
---

<!-- tasks.md — machine-readable task breakdown (source of truth) -->
<!-- Validate: python3 plugins/sdd/skills/spec-draft/scripts/validate_tasks.py tasks.md -->

# Tasks: {FEATURE_NAME}

## Summary

- **Total groups:** {X}
- **Total tasks:** {Y}
- **Phases:** 1 — single phase

---

## Dependency Graph

```mermaid
gantt
    title Task Dependencies
    dateFormat X
    axisFormat %s

    section Database
    sdd.p1.db.1 Create {table_name} table :sdd_p1_db_1, 0, 1

    section Backend
    sdd.p1.be.1 GET /{resource} endpoint :sdd_p1_be_1, after sdd_p1_db_1, 1

    section Web API Sync
    sdd.p1.web_api.1 Run web-api codegen :sdd_p1_web_api_1, after sdd_p1_be_1, 1

    section Frontend
    sdd.p1.fe.1 {Component name} :sdd_p1_fe_1, after sdd_p1_web_api_1, 1
```

**Critical path:** sdd.p1.db.1 → sdd.p1.be.1 → sdd.p1.web_api.1 → sdd.p1.fe.1

---

## Phase 1: Core Implementation (feature-flagged)

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task sdd.p1.db.1: Create {table_name} table

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | _(none)_                           |
| Deployment unit | {unit}                             |
| Implements FRD  | FR-001                             |
| Implements EDD  | Data Model                         |

**Code pointers:**

- `CREATE` — `{service}/src/main/resources/db/migration/com/faire/{service}/v{YYYYMMDDHHmm}__{service}.sqm`
- `PATTERN` — `{service}/src/main/resources/db/migration/com/faire/{service}/` — Follow existing .sqm migrations for structure
- `TEST` — `{service}/src/test/kotlin/com/faire/{service}/{domain}/migration/{TableName}MigrationTest.kt`

**Description:**

Create the `{table_name}` table to persist {entity} entries.
Uses Flyway `.sqm` format; follow existing migrations for structure.

```sql
CREATE TABLE `{table_name}` (
  `id` BIGINT NOT NULL,
  `version` BIGINT NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `brand_token` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_{table_name}_brand` (`brand_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci ROW_FORMAT=DYNAMIC;
```

Acceptance criteria:

- AC1: GIVEN the service starts WHEN Flyway runs migrations THEN the {table_name} table exists with correct schema
- AC2: GIVEN a valid brand_token WHEN inserting a row THEN the row is persisted and readable

Definition of done:

- Migration runs cleanly on local dev
- Rollback migration exists and works

Scope boundaries:

- Does NOT seed data ({task sdd.p1.be.X} handles seeding)
- Does NOT add application-level model ({task sdd.p1.be.Y} handles that)

---

### Group: BE — Backend Services

**Implements:** FR-002, FR-003

#### Task sdd.p1.be.1: GET /{resource} endpoint

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | sdd.p1.db.1                        |
| Deployment unit | {unit}                             |
| Implements FRD  | FR-002                             |
| Implements EDD  | API Spec                           |

**Code pointers:**

- `CREATE` — `{service}/src/main/kotlin/com/faire/{domain}/{FeatureName}Api.kt`
- `CREATE` — `protos/protos-{service}/src/main/proto/faire/{feature}.proto` — request/response messages
- `CALL` — `{ServiceName}.{method}()` — from sdd.p1.be.X
- `PATTERN` — `{path/to/ExistingApi.kt}` — follow for JAX-RS endpoint structure
- `TEST` — `{service}/src/test/kotlin/com/faire/{domain}/{FeatureName}ApiTest.kt`

**Description:**

Create a GET endpoint at `/{resource}` that returns {what}. Gate on
`{FEATURE_FLAG}` using the Faire Settings framework.

Acceptance criteria:

- AC1: GIVEN {precondition} WHEN GET /{resource} is called THEN {expected outcome}
- AC2: GIVEN {precondition} WHEN GET /{resource} is called THEN {expected outcome}

Definition of done:

- Unit tests cover all acceptance criteria
- {Performance or contract assertion}

Scope boundaries:

- Does NOT {exclusion 1} ({which task handles it})
- Does NOT {exclusion 2}

---

<!-- Only include WEB_API group when BE tasks CREATE/MODIFY protos or endpoints (*Api.kt, *Action.kt) -->
<!-- that FE will consume via generated hooks. Remove this group if no new BE API surface is created. -->

### Group: WEB_API — Web API Codegen Sync

**Implements:** FR-002

#### Task sdd.p1.web_api.1: Run web-api codegen for {feature} endpoint

| Field           | Value                               |
| --------------- | ----------------------------------- |
| Priority        | P0                                  |
| Repo            | `git@github.com:Faire/frontend.git` |
| Depends on      | sdd.p1.be.1                         |
| Deployment unit | {unit}                              |
| Implements FRD  | FR-002                              |
| Implements EDD  | API Spec                            |

**Code pointers:**

- `CALL` — `generateWebApiAll script` — triggers BE → S3 code-gen pipeline
- `CALL` — `yarn nx g web-api` — pulls generated types + hooks into frontend repo
- `PATTERN` — `@faire/web-api--source/endpoints/` — verify generated hook exists before FE task starts

**Description:**

Run the web-api code-gen pipeline after the {feature} endpoint is live in backend.
Ensures `@faire/web-api--source` contains the generated TS hook before FE work begins.

Acceptance criteria:

- AC1: GIVEN the BE endpoint is deployed WHEN generateWebApiAll runs THEN the generated hook appears in @faire/web-api--source/endpoints/{endpoint}/
- AC2: GIVEN the generated hook exists WHEN yarn nx g web-api runs THEN the TS types are importable without errors

Definition of done:

- Generated hook file exists and compiles
- No TypeScript errors in hook import

Scope boundaries:

- Does NOT implement UI (FE tasks handle that)
- Does NOT modify backend (sdd.p1.be.1 handles that)

---

### Group: FE — Frontend Components

**Implements:** FR-004, FR-005

#### Task sdd.p1.fe.1: {Component name}

| Field           | Value                               |
| --------------- | ----------------------------------- |
| Priority        | P1                                  |
| Repo            | `git@github.com:Faire/frontend.git` |
| Depends on      | sdd.p1.web_api.1                    |
| Deployment unit | {unit}                              |
| Implements FRD  | FR-004                              |
| Implements EDD  | {Section}                           |

**Code pointers:**

- `CREATE` — `packages/{pkg}/src/components/{feature}/{Component}.tsx`
- `MODIFY` — `packages/{pkg}/src/views/{Parent}.tsx` — add {component} slot
- `CALL` — `useQuery hook from @faire/web-api--source/endpoints/{endpoint}/get-hooks`
- `PATTERN` — `packages/{pkg}/src/components/{similar}/{Similar}.tsx`
- `TEST` — `packages/{pkg}/src/components/{feature}/__tests__/{Component}.test.tsx`

**Description:**

Build the `{ComponentName}` component that {what it does}. Wire to
the GET /{resource} endpoint via `useQuery` hook.

Figma: {figma node URL}

Acceptance criteria:

- AC1: GIVEN {precondition} WHEN {action} THEN {expected outcome}
- AC2: GIVEN {precondition} WHEN {action} THEN {expected outcome}

Definition of done:

- Tests pass: `{command}`
- Renders correctly in Storybook / dev

Scope boundaries:

- Does NOT {exclusion 1}
- Does NOT {exclusion 2}

---

## Phase 2: Cleanup & Hardening

### Group: BG — Background Jobs

**Implements:** FR-XXX

#### Task sdd.p2.bg.1: {Task title}

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P2                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | sdd.p1.be.2                        |
| Deployment unit | {unit}                             |
| Implements FRD  | FR-XXX                             |
| Implements EDD  | {Section}                          |

**Code pointers:**

- `CREATE` — `{path}`
- `PATTERN` — `{path}`
- `TEST` — `{path}`

**Description:**

{What needs to be done and why.}

Acceptance criteria:

- AC1: GIVEN {precondition} WHEN {action} THEN {expected outcome}
- AC2: GIVEN {precondition} WHEN {action} THEN {expected outcome}

Definition of done:

- {Validation}
- {Validation 2}

Scope boundaries:

- Does NOT {exclusion 1}
- Does NOT {exclusion 2}

---

## External Dependencies

- **{e.g., S&A sign-off on metrics}** — blocks: _(none)_
- **{e.g., Design review for banner}** — blocks: _(none)_

---

## Notes

- Assumption: {Assumption 1}
- Open Q: {Question that needs resolution}
