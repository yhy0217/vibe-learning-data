---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - frd.md
---

# Tasks: Remove fixtureLegacyFlag

## Summary

- **Total groups:** 1
- **Total tasks:** 2
- **Phases:** 1 — single phase

---

## Phase 1: Core Implementation

### Group: BE — Backend Cleanup

**Implements:** FR-001, FR-002

#### Task sdd.p1.be.1: Remove fixtureLegacyFlag usage from the call site

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | _(none)_                           |
| Deployment unit | fixtures                           |
| Implements FRD  | FR-001                             |
| Implements EDD  | _(n/a)_                            |

**Code pointers:**

- `MODIFY` — `fixtures/src/main/kotlin/com/faire/fixtures/FixtureCaller.kt` — drop the flag branch
- `PATTERN` — `fixtures/src/main/kotlin/com/faire/fixtures/` — follow existing callers
- `TEST` — `fixtures/src/test/kotlin/com/faire/fixtures/FixtureCallerTest.kt`

**Description:**

Remove the `fixtureLegacyFlag` branch from the caller so it always takes the current path.
Follow test-first: write the failing test that asserts the current path is taken, then make
the minimal edit to remove the branch.

Acceptance criteria:

- AC1: GIVEN the caller runs WHEN it executes THEN it takes the current path without reading the flag

Definition of done:

- Unit test covers the acceptance criterion

Scope boundaries:

- Does NOT delete the flag definition (sdd.p1.be.2 handles that)

---

#### Task sdd.p1.be.2: Delete the fixtureLegacyFlag definition

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | sdd.p1.be.1                        |
| Deployment unit | fixtures                           |
| Implements FRD  | FR-002                             |
| Implements EDD  | _(n/a)_                            |

**Code pointers:**

- `MODIFY` — `fixtures/src/main/kotlin/com/faire/fixtures/FixtureSettings.kt` — remove the flag entry
- `PATTERN` — `fixtures/src/main/kotlin/com/faire/fixtures/` — follow existing settings
- `TEST` — `fixtures/src/test/kotlin/com/faire/fixtures/FixtureSettingsTest.kt`

**Description:**

Delete the `fixtureLegacyFlag` definition now that its only caller no longer reads it. Follow
test-first: write the failing test that asserts the setting is absent, then make the minimal
edit to remove the definition.

Acceptance criteria:

- AC1: GIVEN the settings are loaded WHEN they are inspected THEN the fixtureLegacyFlag entry is absent

Definition of done:

- Unit test covers the acceptance criterion

Scope boundaries:

- Does NOT change the caller (sdd.p1.be.1 handles that)
