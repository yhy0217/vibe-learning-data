# Examples: Task Anatomy

Load this file when writing task descriptions, scope boundaries, or the Summary block.

---

## Full task example (markdown format)

```markdown
#### Task sdd.p1.db.1: Create exclusion_rules table

| Field           | Value                            |
| --------------- | -------------------------------- |
| Priority        | P0                               |
| Repo            | git@github.com:Faire/backend.git |
| Deployment unit | catalogs                         |
| Depends on      | _(none)_                         |
| Implements FRD  | FR-001                           |
| Implements EDD  | Data Model                       |

**Code pointers:**

- `CREATE` — `catalogs/src/main/resources/db/migration/com/faire/catalogs/v202602171200__catalogs.sqm`
- `PATTERN` — `catalogs/src/main/resources/db/migration/com/faire/catalogs/` — follow existing .sqm migrations
- `TEST` — `catalogs/src/test/kotlin/com/faire/catalogs/migration/ExclusionRulesMigrationTest.kt`

**Description:**

Create the `exclusion_rules` table to persist per-brand exclusion entries.
Uses Flyway `.sqm` format; follow existing migrations for structure.

Acceptance criteria:

- AC1: GIVEN the service starts WHEN Flyway runs migrations THEN the exclusion_rules table exists with correct schema
- AC2: GIVEN a valid brand_token WHEN inserting a row THEN the row is persisted and readable

Definition of done:

- Migration runs cleanly on local dev
- Rollback migration exists and works

Scope boundaries:

- Does NOT seed data (sdd.p1.be.X handles seeding)
- Does NOT add application-level model (sdd.p1.be.Y handles that)

Verification commands:

- `./gradlew :catalogs:flywayMigrate` → exit 0
- `./gradlew :catalogs:test --tests "*.ExclusionRulesMigrationTest"` → exit 0
```

**Key rules:**

- `Priority`, `Implements FRD`, and code pointers are structured fields — NOT inside `**Description:**`
- `**Description:**` contains only: what to build, ACs, DoD, scope boundaries
- Group-level `**Implements:**` carries FR-XXX traceability; task-level adds per-task precision

---

## Scope boundaries

Every task split from a larger bundle must name each sibling as a `Does NOT` boundary with its task ID.

```text
Scope boundaries:
- Does NOT implement the product table component (sdd.p1.fe_modal.2 handles that)
- Does NOT implement the reason step (sdd.p1.fe_modal.3 handles that)
```

Tasks that were not split (only task in their group) are exempt — two generic boundaries are sufficient.

**Cross-unit dependency note (append when applicable):**

```text
Cross-unit dependency: this PR must not be merged until sdd.p1.be.1 (catalogs) is merged.
Gate new code behind `FALSE_OOS_BANNER_ENABLED` (default=false) — prevents activation before catalogs is deployed.
```

---

## Task granularity

**Bad (too large — spans multiple concerns):**

```text
sdd.p1.be.1 — Backend implementation
  - Create DB table
  - Build detection service
  - Add REST endpoint
  - Write tests
```

**Good (one concern per task):**

```text
sdd.p1.db.1 — Create false_oos_product_option_exclusion table
sdd.p1.be.1 — FalseOosDetectionService (Shopify + WebBridge RPC calls)
sdd.p1.be.2 — FalseOosExclusionService (exclusion persistence + query)
sdd.p1.be.3 — GET /false-oos/banner endpoint
```

---

## Summary block

Fill after all tasks are written. Replace placeholder with actual counts.

```markdown
## Summary

- **Total groups:** {actual count}
- **Total tasks:** {actual count}
- **Phases:** {N} — {description}
```
