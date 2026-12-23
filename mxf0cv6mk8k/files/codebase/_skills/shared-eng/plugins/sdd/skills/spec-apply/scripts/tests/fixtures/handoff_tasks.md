---
last_modified_at: "2026-03-18T00:00:00Z"
references:
  - prd.md
  - frd.md
  - edd.md
---

# Tasks

<!-- markdownlint-disable MD034 -->

## Phase 1: Core Implementation

### Group: DB — Database Migrations

**Implements:** FR-001

#### Task P1.DB.1: Create false_oos table

| Field           | Value                            |
| --------------- | -------------------------------- |
| Priority        | P0                               |
| Repo            | git@github.com:Faire/backend.git |
| Deployment unit | catalogs                         |
| Depends on      | _(none)_                         |

**Code pointers:**

- `CREATE` — `catalogs/src/main/resources/db/migration/v1__false_oos.sql`

**Description:**

Create the table.

## Phase 2: Frontend Rollout

### Group: WEB_API — Web API Bridge

**Implements:** FR-002

#### Task P2.WEB_API.1: Generate API client

| Field           | Value                             |
| --------------- | --------------------------------- |
| Priority        | P1                                |
| Repo            | git@github.com:Faire/frontend.git |
| Deployment unit | brand-portal                      |
| Depends on      | P1.DB.1                           |

**Code pointers:**

- `CALL` — `generateWebApiAll script` — trigger BE -> FE codegen

**Description:**

Generate the bridge client before the frontend task consumes it.

### Group: BF — Backfill

**Implements:** FR-002

#### Task P2.BF.1: Backfill false_oos table

| Field           | Value                            |
| --------------- | -------------------------------- |
| Priority        | P1                               |
| Repo            | git@github.com:Faire/backend.git |
| Deployment unit | catalogs                         |
| Depends on      | P1.DB.1                          |

**Code pointers:**

- `CREATE` — `catalogs/src/main/kotlin/com/faire/catalogs/backfill/FalseOosBackfill.kt` — register the Backfila job

**Description:**

Populate existing rows before downstream readers depend on the new table.

### Group: RPC_CONFIG — RPC Client Configuration

**Implements:** FR-002

#### Task P2.RPC_CONFIG.1: Wire inventory RPC client

| Field           | Value                            |
| --------------- | -------------------------------- |
| Priority        | P1                               |
| Repo            | git@github.com:Faire/backend.git |
| Deployment unit | catalogs                         |
| Depends on      | P1.DB.1                          |

**Code pointers:**

- `MODIFY` — `catalogs/src/main/kotlin/com/faire/catalogs/config/InventoryServiceClientModule.kt` — add the new client binding

**Description:**

Configure the RPC client before the service starts calling inventory.

### Group: FE — Frontend

**Implements:** FR-002

#### Task P2.FE.1: Render banner

| Field           | Value                             |
| --------------- | --------------------------------- |
| Priority        | P1                                |
| Repo            | git@github.com:Faire/frontend.git |
| Deployment unit | brand-portal                      |
| Depends on      | P1.DB.1                           |

**Code pointers:**

- `MODIFY` — `packages/brand-portal/src/views/products/ProductsPage.tsx` — add banner slot

**Description:**

Render the banner after the backend migration lands.
