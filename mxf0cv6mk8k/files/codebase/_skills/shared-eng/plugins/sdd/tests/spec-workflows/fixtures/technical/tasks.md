---
last_modified_at: "2026-01-01T00:00:00Z"
references:
  - frd.md
  - edd.md
---

# Tasks: Technical Fixture Initiative

## Summary

- **Total groups:** 1
- **Total tasks:** 2
- **Phases:** 1 — single phase

---

## Phase 1: Core Implementation

### Group: BE — Backend Services

**Implements:** FR-001, FR-002

#### Task sdd.p1.be.1: Expose a health probe

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P0                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | _(none)_                           |
| Deployment unit | fixtures                           |
| Implements FRD  | FR-001                             |
| Implements EDD  | API Spec                           |

**Code pointers:**

- `CREATE` — `fixtures/src/main/kotlin/com/faire/fixtures/HealthProbe.kt`
- `PATTERN` — `fixtures/src/main/kotlin/com/faire/fixtures/` — follow existing probes
- `TEST` — `fixtures/src/test/kotlin/com/faire/fixtures/HealthProbeTest.kt`

**Description:**

Expose a health probe. Follow test-first: write the failing test that asserts the probe
returns a status, then add the minimal implementation to make it pass.

Acceptance criteria:

- AC1: GIVEN the service is running WHEN the health probe is invoked THEN the current status is returned

Definition of done:

- Unit test covers the acceptance criterion

Scope boundaries:

- Does NOT record results (sdd.p1.be.2 handles that)

---

#### Task sdd.p1.be.2: Record a probe result

| Field           | Value                              |
| --------------- | ---------------------------------- |
| Priority        | P1                                 |
| Repo            | `git@github.com:Faire/backend.git` |
| Depends on      | sdd.p1.be.1                        |
| Deployment unit | fixtures                           |
| Implements FRD  | FR-002                             |
| Implements EDD  | Data Model                         |

**Code pointers:**

- `CREATE` — `fixtures/src/main/kotlin/com/faire/fixtures/ProbeResultStore.kt`
- `PATTERN` — `fixtures/src/main/kotlin/com/faire/fixtures/` — follow existing stores
- `TEST` — `fixtures/src/test/kotlin/com/faire/fixtures/ProbeResultStoreTest.kt`

**Description:**

Record each probe result. Follow test-first: write the failing test that asserts a result is
recorded, then add the minimal implementation to make it pass.

Acceptance criteria:

- AC1: GIVEN a completed probe WHEN the result is available THEN the system records it for later inspection

Definition of done:

- Unit test covers the acceptance criterion

Scope boundaries:

- Does NOT expose the probe (sdd.p1.be.1 handles that)
