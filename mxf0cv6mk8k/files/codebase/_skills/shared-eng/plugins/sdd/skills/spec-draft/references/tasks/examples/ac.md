# Examples: Acceptance Criteria

Load this file when writing or reviewing ACs for any task type.

---

## Format

Use `AC{N}: GIVEN ... WHEN ... THEN ...` for all ACs. Each AC must have a real precondition, observable action, and testable outcome.

```text
Acceptance criteria:
- AC1: GIVEN {real precondition} WHEN {action} THEN {observable outcome}
- AC2: GIVEN {error/edge case} WHEN {action} THEN {expected handling}
```

---

## DB task

```text
Acceptance criteria:
- AC1: GIVEN the service starts WHEN Flyway runs migrations THEN the exclusion_rules table exists with correct schema
- AC2: GIVEN a valid brand_token WHEN inserting a row THEN the row is persisted and readable
- AC3: GIVEN a rollback is triggered WHEN the migration is reversed THEN the table is removed cleanly
```

---

## BE endpoint task

```text
Acceptance criteria:
- AC1: GIVEN a brand with feature flag enabled WHEN GET /false-oos/banner is called THEN response includes shouldShowBanner=true and falseOosCount
- AC2: GIVEN a brand with feature flag disabled WHEN GET /false-oos/banner is called THEN response returns shouldShowBanner=false
- AC3: GIVEN an unauthenticated request WHEN GET /false-oos/banner is called THEN response returns 401
- AC4: GIVEN 100 concurrent requests WHEN the endpoint is called THEN p95 response time is under 200ms
```

---

## FE component task

```text
Acceptance criteria:
- AC1: GIVEN the feature flag is enabled and falseOosCount > 0 WHEN the brand portal loads THEN the false OOS banner is visible
- AC2: GIVEN the feature flag is disabled WHEN the brand portal loads THEN no banner is rendered
- AC3: GIVEN falseOosCount is 0 WHEN the brand portal loads THEN banner is not shown
```

---

## Infrastructure task (setting / codegen)

Infrastructure tasks MUST have at least one behavioral AC — not just compile/build checks.

**Feature setting (`*Setting.kt`):**

```text
Acceptance criteria:
- AC1: GIVEN the setting is false WHEN the gated endpoint is called THEN response returns 403
- AC2: GIVEN the setting is true WHEN the gated endpoint is called THEN normal response is returned
```

**WEB_API codegen — keep these verbatim:**

```text
Acceptance criteria:
- AC1: GIVEN the BE endpoint is deployed WHEN generateWebApiAll runs THEN the generated hook appears in @faire/web-api--source/endpoints/{endpoint}/
- AC2: GIVEN the generated hook exists WHEN yarn nx g web-api runs THEN the TS types are importable without errors
```

**Banned as sole AC** — never emit these alone:

- `THEN the file compiles without errors`
- `THEN the setting is defined`
- `THEN no TypeScript errors`
