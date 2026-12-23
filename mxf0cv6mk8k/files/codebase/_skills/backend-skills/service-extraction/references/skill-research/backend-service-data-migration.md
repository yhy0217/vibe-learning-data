# Backend to Service Data Migration (Phase 2)

> **Source**: Google Doc `1nkzadFvsr-QN6ob-_u20pARKe3k5v_jmWHSRgwXXhlQ`  
> **Original**: [View document](https://docs.google.com/document/d/1nkzadFvsr-QN6ob-_u20pARKe3k5v_jmWHSRgwXXhlQ)

## Overview

Phase 2 of service extraction focuses on **data migration** — transferring table ownership from
the monolith's database to the new service's database while maintaining data consistency and
system availability.

## Prerequisites

Before starting Phase 2:

- **Phase 1 complete**: All writes to migrating entities must already be split into isolated
  transactions (see [Split Data and Business Logic Phases](split-data-business-logic-phases.md))
- **gRPC endpoints ready**: Service must expose gRPC APIs for all operations that monolith needs
- **Replication infrastructure**: Event-based replication mechanism must be in place

## Migration Patterns

### Pattern 1: Dual-Write with Migration

**When to use**: Migrating tables with NO active writes from monolith

**Steps**:

1. **Enable dual writes**: Monolith writes to both local table and service via gRPC
2. **Backfill service database**: Copy existing data to service database
3. **Switch reads**: Monolith reads from service (via gRPC or replicated view)
4. **Disable monolith writes**: Service becomes sole writer
5. **Drop monolith table**: Clean up after validation period

### Pattern 2: Event-Based Replication

**When to use**: Service owns the data, monolith needs read-only access

**Implementation**:

1. Service publishes events on entity changes (create/update/delete)
2. Monolith consumes events and updates local replicated view
3. Monolith reads from replicated view (no cross-service calls for reads)

**Example**: DbBrandCustomer replication from CRM service to monolith

```kotlin
// Service entity implements PublishableEntity:
@Entity
@Table(name = "brand_customers")
class DbBrandCustomer : PublishableEntity {
  // PublishableEntity automatically handles event publishing
  // on create/update/delete operations
}

// Monolith consumer:
class BrandCustomerEventConsumer {
  fun handle(event: BrandCustomerUpdatedEvent) {
    transactor.callPrimary { session ->
      // Update replicated view
      val view = session.findByToken<DbBrandCustomerView>(event.token)
      view.applyUpdates(event)
      session.update(view)
    }
  }
}
```

**Note**: Use `PublishableEntity` implementations to automatically publish replication events.
Manual event publishing is handled by the framework.

### Pattern 3: Replicated Entity Views

**When to use**: Monolith needs limited read access to service-owned tables

**Implementation**: Service exposes read-only view entities with only required fields

```kotlin
// Monolith defines what it needs:
interface DbBrandsImageReplicatedView : DbEntity {
  val id: Id<DbBrandsImageView>
  val token: Token<IMAGE>
  val url: String?
  val imageType: ImageType?
  // Only fields actually read by monolith
}

// Service provides full entity implementing the interface:
@Entity
@Table(name = "images")
class DbBrandsImageView : DbBrandsImageReplicatedView {
  // ... full implementation including all fields ...
}
```

## Data Consistency Guarantees

**During Migration**:

- **Eventual consistency**: Replicated views may lag behind service database by seconds
- **Strong consistency**: Critical operations use synchronous gRPC calls to service
- **Conflict resolution**: Service database is source of truth for all conflicts

**Post-Migration**:

- **Service database**: Strongly consistent, single source of truth
- **Replicated views**: Eventually consistent, read-only
- **Cross-service calls**: Use gRPC with retry and timeout policies

## Migration Validation

1. **Data correctness**: Compare record counts and sample data between databases
2. **Performance testing**: Ensure replication lag stays within acceptable bounds
3. **Rollback capability**: Verify ability to switch back to monolith writes
4. **Monitoring**: Alert on replication lag, event processing failures, data mismatches

## Rollback Procedure

If issues arise during migration:

1. **Stop service writes**: Disable new writes to service database
2. **Re-enable monolith writes**: Switch write path back to monolith
3. **Backfill service database**: Copy any missed data from monolith to service
4. **Validate consistency**: Compare data before resuming migration

## Migration Coordination

**Database Changes**:

- Service database migrations run independently
- Monolith view table migrations coordinated with replication events
- Both must support mixed-version deployments

**Deployment Order**:

1. Deploy service with new tables and gRPC endpoints
2. Enable dual-write in service (writes to both mysql and crdb)
3. Backfill crdb database
4. Enable event replication into mysql / crdb
5. Incremental cut over reading from tables based on setting
6. Drop monolith table (after validation period)

## Reference Implementations

- **Replicated view**: See the [replicated-view playbook](../replicated-view.md) for creating read-only
  view entities
- **Migrating entity**: See the [migrating-entity playbook](../migrating-entity.md) for moving entities
  (source of truth transfer)
- **Transaction split**: See the [transaction-split playbook](../transaction-split.md) for Phase 1 preparation
- **CRM replication**: DbBrandCustomer event-based replication example

## Known Challenges

**Transitive Dependencies**: If entity A references entity B, and both are migrating, B must
migrate first. Use the [analyze-migration-dependency playbook](../analyze-migration-dependency.md) to map dependencies.

**Circular References**: Rare but require special handling — typically break circle with
nullable foreign keys or phased migration.

**Large Tables**: Backfill may take hours/days. Use batched backfill with progress tracking
and ability to resume.
