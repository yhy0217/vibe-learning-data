# Service Extraction: Migrate Entity (Source of Truth Transfer)

Move a database entity from the backend monolith to a service's persistence module during
**Phase 1** (shared-DB, business logic extraction) of service extraction. The service becomes
the source of truth with full read/write access.

**Scope:** This skill covers the physical move of an entity and its registration in the new
service. It does **not** cover data-migration-phase prerequisites (denormalization, backfills,
column additions) or Phase 2 (separate-DB migration). If the entity still has join references
to monolith classes that need denormalization, that work must be completed first — see the
pre-requisite check below.

## Input Parameters

| Parameter  | Required | Description                                              |
| ---------- | -------- | -------------------------------------------------------- |
| `$ENTITY`  | Yes      | Monolith entity class (e.g., `DbAddress`, `DbBrandLead`) |
| `$SERVICE` | Yes      | Target service (e.g., `brands`, `shipping`, `orders`)    |
| `$FEATURE` | Inferred | Feature-level module within the service                  |

### Inference Heuristics

**Feature module:** Search for existing `$SERVICE-*-migrating-persistence` projects. Check which
feature projects reference the entity. If ambiguous, ask the user.

**Confirming migration mode:** If the entity's `@TagProductArea` belongs to the target service's
domain, this is likely correct (service taking ownership). If it belongs to a different domain,
the user probably wants a replicated view instead — confirm before proceeding.

---

## Naming Conventions

| Component     | Pattern                           | Example                         |
| ------------- | --------------------------------- | ------------------------------- |
| Entity Module | `$ServiceMigratingEntitiesModule` | `BrandsMigratingEntitiesModule` |

- The entity keeps its original name (e.g., `DbBrandAccount` stays `DbBrandAccount`)
- `@Entity` and `@Table` annotations remain unchanged
- Package is updated to `com.faire.$SERVICE`

### Package Conventions

All service code is rooted under `com.faire.$SERVICE` (e.g., `com.faire.brands`). Determine the
correct root package by reading existing files in the target persistence module — look at what
package the entities module and other entities use. The monolith (`backend/`) is an exception
and does not use a service prefix.

---

## Workflow

### Pre-Requisite: Verify Denormalization Is Complete

Before moving an entity, **all** `@JoinColumn`/`@ManyToOne` references to monolith entities
that will NOT exist in the target module must already be replaced with `Token<>` columns.

**How to check:** Read the entity class and look for `@ManyToOne` or `@JoinColumn`
annotations. For each one, check whether the joined entity will also exist in the target
module (as a migrating entity or replicated view). If not, the join must be denormalized to
a token column first — this is data-migration-phase work that must be completed before this
skill applies. Stop and inform the user.

### Step 0: Preflight Checks

1. **Check if already migrated:** Search for the entity class name in the service's persistence
   module. If found, confirm with the user whether they want to update it or migrate a
   different entity.

2. **Read the monolith entity:** Find it in `backend/backend-*-persistence/` and read fully.
   Record:

   - Table name from `@Table(name = ...)`
   - Whether it extends `DbExposedEntity<TOKEN_TYPE>` (has a token)
   - Whether it extends `DbTimestampedEntity` (has created_at/updated_at)
   - All relationship annotations (`@ManyToOne`, `@OneToOne`, `@OneToMany`, `@JoinColumn`)
   - The `@TagProductArea` value

3. **Check transitive join dependencies:** For each relationship, verify the joined entity is
   already migrated (as a view entity or migrating entity) in the target service. If not, it
   must be migrated first (depth-first). Inform the user about these dependencies before
   proceeding.

### Step 1: Determine Target Project

Entities go in **feature-level** persistence modules, not the top-level service module:

```text
$SERVICE/$SERVICE-$FEATURE/$SERVICE-$FEATURE-migrating/$SERVICE-$FEATURE-migrating-persistence/
```

Examples:

- `brands/brands-loyalty/brands-loyalty-migrating/brands-loyalty-migrating-persistence/`
- `shipping/shipping-migrating/shipping-migrating-persistence/`

Fall back to `$SERVICE-migrating-persistence` only if no feature-level module exists. If the
correct module is unclear, ask the user.

### Step 2: Move the Entity

1. Use `git mv` to move the entity file from `backend/backend-*-persistence/` to the target
   module's `src/main/kotlin/` directory (preserves git history)
2. Update the `package` declaration to match the target module (rooted under `com.faire.$SERVICE`)
3. Retain the original `@TagProductArea` (do NOT change to `*_MIGRATION`)
4. Keep all existing fields, annotations, relationships, and behavior
5. Keep `@Entity` and `@Table` annotations unchanged
6. Update any internal references to other entities that have already been migrated

### Step 3: Move Associated Code

- **Query objects:** Move the `Queries` object class that is named after the entity (e.g.,
  `DbBrandLoyaltyProgramEnrollment` → `BrandLoyaltyProgramEnrollmentQueries`). A query object
  is tightly coupled if it is defined in the same persistence module as the entity and its
  queries operate exclusively on that entity's table.
- **Factory classes:** Move the entity's factory class if one exists (e.g., `DbBrandOrderFactory`
  or a nested `Factory` class within the entity).

### Step 4: Update Imports

1. Search for the old import path across the entire repository
2. Replace with the new package path (rooted under `com.faire.$SERVICE`)
3. Compile the affected projects to verify:

   ```bash
   bazel build //$SERVICE_PROJECT/... //backend/...
   ```

4. Fix any remaining compilation errors from broken imports

### Step 5: Register in Entities Module

Add the moved entity to `$ServiceMigratingEntitiesModule`:

```kotlin
object $ServiceMigratingEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        // ... existing entities (keep sorted alphabetically)
        Db$ENTITY_NAME::class,
    )
}
```

If the entity has a token type, also add to `entityTokenTypes`:

```kotlin
override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
    // ... existing mappings
    TokenType.$TOKEN_TYPE to Db$ENTITY_NAME::class,
)
```

### Step 6: Validate

```bash
bazel build //$MONOLITH_PROJECT/... //$SERVICE_PROJECT/...   # Bazel-owned modules — see run-bazel (detekt targets there build, not test); a plain bazel build does NOT run dependency-health or product-area checks
bazel build --config=deplint //$SERVICE_PROJECT/...   # cross-service dependency rules — opt-in, enforced only for services listed in ENFORCED_SERVICES (tools/dependency_linter/config.bzl); see ../../fix-bazel/SKILL.md
```

---

## Relationship (Join) Rules

Migrating entities can join to **view entities or other migrating entities**. Copy the
relationship annotation type from the monolith entity (`@ManyToOne`, `@OneToOne`, etc.) — do
not assume `@ManyToOne`.

When joining to a **replicated view entity**, the property type must be the **interface**
(e.g., `DbBrandsDocument`) and `targetEntity` must specify the **concrete view entity class**
(e.g., `DbDocumentViewById::class`). When joining to another **migrating entity**, use the
entity class directly (e.g., `DbBrandAccount`) with no `targetEntity` needed.

**Critical:** Change **both** `targetEntity` AND the field type when rewiring relationships to
view classes. Changing only `targetEntity` without also changing the field type causes
`ClassCastException` at runtime.

If a join target has not yet been migrated to the service, it must be migrated first
(depth-first) before the current entity can be created. See Step 0.3.

## Association Tables for Cross-Service Relationships

When two entities are linked by a junction/association table and they end up in different
services, the junction table belongs in the service that **creates and manages the rows** in
that table. To determine this: search the codebase for insert/update calls on the junction
table — the module that writes to it is the owner. If both services write to it, the junction
table stays in the monolith until ownership is resolved. Use token columns only — no
`@ManyToOne`:

```kotlin
// Owned by MONOLITH (orders domain), NOT by shipping service.
@YawnEntity
@Table(name = "shipment_associations")
class DbShipmentAssociation internal constructor() : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @Column(name = "return_order_token")
    var returnOrderToken: Token<RETURN_ORDER>? = null
}
```

## Testing Migrating Entities

Migrating entities are writable — they do **not** need `DbTestSetup*` test entities. Tests
use the entity's own factory or create methods directly.

Test setup entities (`DbTestSetup*`) are only needed for **replicated view entities** (which
are read-only in the service and need a writable test copy). See the
[replicated-view playbook](replicated-view.md) for that pattern.

For integration tests in the extracted service, create data through
`ServiceEventFixture.createX()` extension methods, not through direct `Factory.create()` calls.
Direct factory calls bypass event replication and leave test state inconsistent with production
behavior.

## Detekt Baseline Migration

When moving an entity, check if the source package's `detekt-baseline.xml` has entries
for the entity file. If so, move those `<ID>` entries to the `detekt-baseline.xml` of the target
file's package (the directory of its nearest `BUILD.bazel`). If that baseline doesn't exist, create it
with the standard XML structure.

---

## Templates

### Canonical Example: DbBrandAccountCatalog

A migrating entity looks like a normal writable entity — no `ReadOnlyEntity` listener, full
write capability. This example demonstrates both join types: `@ManyToOne` to another migrating
entity and `@OneToOne` to replicated view entities.

Note how joins to replicated view entities use the **interface type** for the property
(e.g., `DbBrandsDocument`, `DbBrandsBulkProductsImportRun`) but specify the **concrete view
entity class** in `targetEntity` (e.g., `DbDocumentViewById::class`,
`DbBulkProductsImportRunViewById::class`).

```kotlin
package com.faire.brand

@YawnEntity
@Entity
@Table(name = "brand_account_catalogs")
@TagProductArea(BRAND_ONBOARDING)
class DbBrandAccountCatalog : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    override lateinit var id: Id<DbBrandAccountCatalog>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    // @ManyToOne join to another migrating entity — uses the entity class directly
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var brandAccount: DbBrandAccount

    // @OneToOne join to a replicated view — property type is the interface,
    // targetEntity is the concrete view entity class
    @OneToOne(fetch = FetchType.LAZY, targetEntity = DbDocumentViewById::class)
    @JoinColumn
    lateinit var catalog: DbBrandsDocument

    // Nullable @OneToOne join to a replicated view
    @OneToOne(fetch = FetchType.LAZY, targetEntity = DbBulkProductsImportRunViewById::class)
    @JoinColumn
    var bulkProductImportRun: DbBrandsBulkProductsImportRun? = null

    @Column
    var deleted: Boolean = false

    companion object {
        fun create(
            session: WriteSession,
            dbBrandAccount: DbBrandAccount,
            dbDocument: DbBrandsDocument,
        ): DbBrandAccountCatalog {
            val newCatalog = DbBrandAccountCatalog()
            newCatalog.id = Id.generate()
            newCatalog.brandAccount = dbBrandAccount
            newCatalog.catalog = dbDocument
            newCatalog.deleted = false
            session.save(newCatalog)

            return newCatalog
        }
    }
}
```

Key characteristics of a migrating entity:

- No `@EntityListeners(ReadOnlyEntity::class)`
- Has `@Version` for optimistic locking
- Has writable fields (no `updatable = false, insertable = false`)
- Retains original `@TagProductArea` (e.g., `BRAND_ONBOARDING`, not `*_MIGRATION`)
- Joins to **migrating entities** use the class directly (e.g., `DbBrandAccount`)
- Joins to **replicated view entities** use the interface type for the property but specify
  `targetEntity` with the concrete view class (e.g., `DbBrandsDocument` property with
  `targetEntity = DbDocumentViewById::class`)

---

## Bazel Commands

Run Bazel commands as described in `run-bazel`, and:

- Use a 600000ms (10 min) timeout
- Batch multiple targets into a single command when possible

## Troubleshooting

| Error                       | Cause                     | Fix                                                       |
| --------------------------- | ------------------------- | --------------------------------------------------------- |
| `DuplicateMappingException` | `@Entity(name)` collision | Use a unique entity name                                  |
| Broken imports after move   | Old import paths remain   | Search and replace old package path across the repository |

## Validation Checklist

Before submitting:

- [ ] Entity moved to correct feature-level persistence module
- [ ] Package declaration updated to `com.faire.$SERVICE`
- [ ] Original `@TagProductArea` retained (not changed to `*_MIGRATION`)
- [ ] All imports updated across monolith and service
- [ ] Relationship annotations match the original (`@ManyToOne`, `@OneToOne`, etc.)
- [ ] Join targets are already migrated (can join to view or migrating entities)
- [ ] Entity registered in `$ServiceMigratingEntitiesModule` (sorted alphabetically)
- [ ] All `@JoinColumn`/`@ManyToOne` to monolith entities denormalized to tokens before move
- [ ] Integration tests use `ServiceEventFixture.createX()`, not direct `Factory.create()`
- [ ] Detekt baseline entries moved if applicable
- [ ] Detekt passes on the migrating persistence project
- [ ] `bazel build --config=deplint //<service>/...` passes on the service project
- [ ] Monolith compiles after import updates

## Related Playbooks

- [plan-refactor playbook](plan-refactor.md) — Planning the overall service extraction
- [replicated-view playbook](replicated-view.md) — Creating read-only view entities
- [guardrails playbook](guardrails.md) — Cross-cutting implementation rules for every extraction PR
- [transaction-split playbook](transaction-split.md) — Splitting transactions before converting to RPC
