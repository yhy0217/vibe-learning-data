# Service Extraction: Split Data and Business Logic Phases

> **Source**: Google Doc `1qcUe-Xob9uodIFW9FpRC-cjvfBuRq-qST47epZ1AlxM`  
> **Original**: [View document](https://docs.google.com/document/d/1qcUe-Xob9uodIFW9FpRC-cjvfBuRq-qST47epZ1AlxM)

## Overview

Service extraction follows a **two-phase approach** to safely migrate functionality from the
monolith to new services while maintaining system reliability and data consistency.

## Phase 1: Split Data and Business Logic

**Goal**: Decouple writes to migrating entities from other database operations, preparing code
for eventual conversion to gRPC calls.

**Key Pattern**: Writes to migrating entities must be isolated into their own transactions because
gRPC calls cannot run inside database transactions.

### What Changes in Phase 1

1. **Transaction Splitting**: Separate writes to migrating entities from writes to other entities
2. **Service Method Creation**: Create new methods in migrating service modules that accept tokens
   (not DbEntity instances or WriteSession)
3. **View Entity Creation**: Create read-only view entities for monolith tables that the migrating
   service needs to read
4. **Interface Separation**: Implement shared interfaces so both monolith and service can work
   with the same entity abstractions

### What Does NOT Change in Phase 1

- **Database ownership**: All tables remain in the shared database owned by the monolith
- **Data access**: Both monolith and service read/write directly to the database
- **No gRPC calls**: Service methods are called directly via dependency injection (not over the network)
- **Reads**: Read operations on migrating entities do not need to change

### Example Workflow (Phase 1)

```kotlin
// Before:
// Monolith Method:
transactor.callPrimary {
  session.update(dbBrandAccount)    // migrating entity
  session.update(dbBrandLead)       // other entity
}

// After Phase 1:
// Monolith Method:
transactor.callPrimary {
  session.update(dbBrandLead)       // other entity only
}
brandAccountCRUDService.updateAccount(brandToken)  // outside transaction

// Brands Service (brands-migrating):
fun updateAccount(brandToken: Token<BRAND>) {
  transactor.callPrimary { session ->
    val dbAccount = BrandAccountQueries.findByToken(session, brandToken)
    // ... update logic ...
    session.update(dbAccount)
  }
}
```

## Phase 2: Data Migration and Service Independence

**Goal**: Transfer data ownership to the new service and establish service-to-service
communication via gRPC.

### What Changes in Phase 2

1. **Data Ownership Transfer**: Migrating entities' tables are transferred to the new service's database
2. **gRPC Communication**: Monolith calls new service via gRPC instead of direct dependency injection
3. **Replication Layer**: Data is replicated from service back to monolith as needed for reads
4. **Service Deployment**: New service becomes independently deployable

### Migration Mechanisms (Phase 2)

See [Backend to Service Data Migration](backend-service-data-migration.md) for detailed Phase 2
data migration patterns.

## Why Two Phases?

**Risk Mitigation**: Splitting into two phases allows each phase to be independently validated
and rolled back if needed.

**Complexity Management**: Phase 1 focuses on code refactoring without data migration complexity.
Phase 2 focuses on data migration without code refactoring complexity.

**Incremental Delivery**: Teams can complete Phase 1 for multiple features before beginning
Phase 2 migrations, enabling better batching and coordination.

## Reference Implementations

- **Transaction Split**: See the [transaction-split playbook](../transaction-split.md)
- **Replicated View**: See the [replicated-view playbook](../replicated-view.md)
- **Migrating Entity**: See the [migrating-entity playbook](../migrating-entity.md)
- **Endpoint Migration**: See `service-extraction-endpoint-migrator` agent

## Canonical Examples

- **Brands Service**: DbBrandAccount, DbBrandLead extraction (PRs #233237, #233812, #236651)
- **Shipping Service**: Shipment-related entities
- **CRM Service**: DbBrandCustomer extraction
