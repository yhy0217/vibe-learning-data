# Service Extraction: Create Replicated View Entity

Create a read-only replicated view entity so a service can read data from a monolith-owned
table during the **business logic phase** of service extraction. The monolith remains source
of truth; the service gets a projected, read-only view with only the fields it needs.

## Input Parameters

| Parameter  | Required | Description                                              |
| ---------- | -------- | -------------------------------------------------------- |
| `$ENTITY`  | Yes      | Monolith entity class (e.g., `DbAddress`, `DbBrandLead`) |
| `$SERVICE` | Yes      | Target service (e.g., `brands`, `shipping`, `orders`)    |
| `$FEATURE` | Inferred | Feature-level module within the service                  |
| `$FIELDS`  | Inferred | Fields the service needs                                 |

### Inference Heuristics

**Feature module:** Search for existing `$SERVICE-*-migrating-persistence` projects. Check which
feature projects reference the entity. If ambiguous, ask the user.

**Fields:** Search how the entity is used in the monolith code that will be moved to the target
service — look for field accesses, query projections, and wire conversions in the monolith
classes that reference the entity. The view entity doesn't exist in the target service yet, so
the service codebase won't have any accesses to search. The goal is to identify which fields
the code being extracted actually needs. Always include `id` and `token` (if the entity has
one). Determining which fields to include is the hardest part of this process — if usage is
unclear or ambiguous, ask the user rather than guessing.

---

## Naming Conventions

| Component     | Pattern                                    | Example                          |
| ------------- | ------------------------------------------ | -------------------------------- |
| Interface     | `Db$SERVICE_CAP$ENTITY_NAMEReplicatedView` | `DbBrandsRetailerReplicatedView` |
| View Entity   | `Db$SERVICE_CAP$ENTITY_NAMEView`           | `DbBrandsRetailerView`           |
| Entity Module | `$ServiceMigratingEntitiesModule`          | `BrandsMigratingEntitiesModule`  |

- `$SERVICE_CAP` = capitalized service name (e.g., `Brands`, `Shipping`)
- `$ENTITY_NAME` = entity name without the `Db` prefix (e.g., `Address`, `BrandLead`)
- `@Entity(name = ...)` values: `"$SERVICE_$ENTITY_snake_case_view"` for views

### Package Conventions

All service code is rooted under `com.faire.$SERVICE` (e.g., `com.faire.brands`). Determine the
correct root package by reading existing files in the target persistence module — look at what
package the entities module and other entities use. The monolith (`backend/`) is an exception
and does not use a service prefix.

| Component       | Package                               | Example                             |
| --------------- | ------------------------------------- | ----------------------------------- |
| Interface       | `com.faire.$SERVICE.replicated_views` | `com.faire.brands.replicated_views` |
| View Entity     | `com.faire.$SERVICE.replicated_views` | `com.faire.brands.replicated_views` |
| Entities Module | `com.faire.$SERVICE`                  | `com.faire.brands`                  |

---

## Workflow

### Step 0: Preflight Checks

1. **Check if already migrated:** Search for `Db*$ENTITY_NAME*View` or
   `Db*$ENTITY_NAME*ReplicatedView` in the service's persistence module. If found, confirm
   whether the user wants to add columns (see [Adding Columns to an Existing View](#adding-columns-to-an-existing-view))
   or create a different entity.

2. **Read the monolith entity:** Find it in `backend/backend-*-persistence/` and read fully.
   Record:

   - Table name from `@Table(name = ...)`
   - Whether it extends `DbExposedEntity<TOKEN_TYPE>` (has a token)
   - Whether it extends `DbTimestampedEntity` (has created_at/updated_at)
   - All relationship annotations (`@ManyToOne`, `@OneToOne`, `@OneToMany`, `@JoinColumn`)
   - The `@TagProductArea` value

3. **Check transitive join dependencies:** For each relationship the view needs, verify the
   joined entity is already migrated as a view entity in the target service. If not, it must
   be migrated first (depth-first). Inform the user about these dependencies before proceeding.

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

Read `product_area_default` on the target module's `src/main/kotlin/BUILD.bazel` target — use this
for `@TagProductArea` on the new view entity.

### Step 2: Create the Interface

Location: `src/main/kotlin/com/faire/$SERVICE/replicated_views/`

- Extends `DbEntity` (or also `DbExposedEntity<TOKEN_TYPE>` if the entity has a token)
- Only fields the service actually needs — minimal subset
- All properties use `val` (read-only contract)
- Id uses covariant type: `Id<out Db$SERVICE_CAP$ENTITY_NAMEReplicatedView>`
- No JPA annotations on the interface

### Step 3: Create the View Entity

Location: `src/main/kotlin/com/faire/$SERVICE/replicated_views/`

- `@EntityListeners(ReadOnlyEntity::class)` — enforces read-only at runtime
- All `@Column` must include `updatable = false, insertable = false`
- All `@JoinColumn` must include `updatable = false, insertable = false`
- `@Entity(name = ...)` must be unique (e.g., `"brands_retailer_view"`)
- Implements `SerializableForHibernateBugHHH7668`
- Extends `DbTimestampedEntity()` if the table has timestamp columns
- Uses `@TagProductArea` with the module's `defaultProductArea`

### Step 4: Update the Monolith Entity

- Add the interface to the entity's supertype list
- Add `override` modifier to fields that satisfy the interface
- This is a non-breaking, no-op change — fields already exist

### Step 5: Register in Entities Module

- Add view entity to `$ServiceMigratingEntitiesModule` (sorted alphabetically)
- The module extends `AbstractEntitiesModule` with `override val entities: Set<KClass<out DbEntity>>`

### Step 6: Validate

Run these Bazel commands:

```bash
bazel build //$SERVICE_PROJECT/...   # Bazel-owned modules — see run-bazel (detekt targets there build, not test); a plain bazel build does NOT run dependency-health or product-area checks
bazel build --config=deplint //$SERVICE_PROJECT/...   # cross-service dependency rules — opt-in, enforced only for services listed in ENFORCED_SERVICES (tools/dependency_linter/config.bzl); see ../../fix-bazel/SKILL.md
```

---

## Adding Columns to an Existing View

When adding a column to an already-migrated entity, follow this order:

1. **Interface:** Add the new property
2. **View entity:** Add the column override with `updatable = false, insertable = false`
3. **Monolith entity:** Add `override` to the existing column

---

## Column Type Rules

| Column Type                                   | Declaration             | Annotation                                                                                                               |
| --------------------------------------------- | ----------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| Non-null reference (`String`, `Token`, `Id`)  | `lateinit var`          | `@Column(nullable = false, updatable = false, insertable = false)`                                                       |
| Non-null primitive (`Boolean`, `Int`, `Long`) | `var x: Type = default` | `@Column(nullable = false, updatable = false, insertable = false)`                                                       |
| Nullable                                      | `var x: Type? = null`   | `@Column(updatable = false, insertable = false)`                                                                         |
| Enum                                          | `lateinit var` or `var` | Add `@Enumerated(EnumType.STRING)`                                                                                       |
| Relationship                                  | `lateinit var`          | Match the monolith's annotation (`@ManyToOne`, `@OneToOne`, etc.) + `@JoinColumn(updatable = false, insertable = false)` |

Kotlin does not allow `lateinit` on primitive types — always use a default value instead.

## Relationship (Join) Rules

Join targets must already be registered in the service's persistence module. Replicated view
entities can **only** join to **other view entities** — never to monolith entities directly.

When declaring a relationship:

1. The **interface** property type must use the service's entity class (e.g.,
   `val brand: DbBrandsBrandViewById?`), not the monolith class
2. The **view entity** relationship annotation must include
   `targetEntity = ServiceViewEntityClass::class` so Hibernate resolves the correct concrete class
3. Copy the relationship annotation type from the monolith entity (`@ManyToOne`, `@OneToOne`,
   etc.) — do not assume `@ManyToOne`

If a join target has not yet been migrated to the service, it must be migrated first
(depth-first) before the current entity can be created. See Step 0.3.

## Refactoring Non-Compliant Entities

If an existing entity doesn't follow the correct pattern (missing interface, wrong naming, no
`ReadOnlyEntity` listener), offer to refactor it:

1. Read the existing view entity and identify all current fields
2. Ask the user which fields should be in the interface (default to all current fields)
3. Create the missing `Db$SERVICE_CAP$ENTITY_NAMEReplicatedView` interface
4. Rename the view entity if needed (e.g., `DbBrandPromoCollectionView` ->
   `DbBrandsBrandPromoCollectionView`)
5. Update view to implement the interface, ensure `@EntityListeners(ReadOnlyEntity::class)`
6. Update monolith entity to implement the interface
7. Update all imports across the codebase
8. Validate

---

## Templates

### Interface Template

```kotlin
package com.faire.$SERVICE.replicated_views

interface Db$SERVICE_CAP$ENTITY_NAMEReplicatedView : DbEntity {
    override val id: Id<out Db$SERVICE_CAP$ENTITY_NAMEReplicatedView>
    val $field1: $Type1
    val $field2: $Type2?
}
```

If the entity uses `DbExposedEntity` (has a token), extend that too:

```kotlin
interface Db$SERVICE_CAP$ENTITY_NAMEReplicatedView : DbEntity, DbExposedEntity<$TOKEN_TYPE> {
    override val id: Id<out Db$SERVICE_CAP$ENTITY_NAMEReplicatedView>
    // fields...
}
```

### View Entity Template

```kotlin
package com.faire.$SERVICE.replicated_views

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "$SERVICE_$ENTITY_snake_case_view")
@Table(name = "$TABLE_NAME")
@TagProductArea(ProductArea.$DEFAULT_PRODUCT_AREA)
class Db$SERVICE_CAP$ENTITY_NAMEView :
    Db$SERVICE_CAP$ENTITY_NAMEReplicatedView,
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var id: Id<Db$SERVICE_CAP$ENTITY_NAMEView>

    // Nullable field
    @Column(updatable = false, insertable = false)
    override var $nullableField: $Type? = null

    // Non-null reference type
    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var $nonNullField: $Type

    // Non-null primitive (no lateinit)
    @Column(nullable = false, updatable = false, insertable = false)
    override var $primitiveField: Boolean = false

    // Enum field
    @Column(nullable = false, updatable = false, insertable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var $enumField: $EnumType

    // Relationship — copy annotation type from monolith (@ManyToOne, @OneToOne, etc.)
    @ManyToOne(fetch = FetchType.LAZY, targetEntity = Db$SERVICE_CAP$JoinedEntityView::class)
    @JoinColumn(name = "$join_column", updatable = false, insertable = false)
    lateinit var $relationship: Db$SERVICE_CAP$JoinedEntityView
}
```

### Monolith Entity Update

Add the interface to the monolith entity's supertype list and `override` matching fields:

**Before:**

```kotlin
class Db$ENTITY internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<$TOKEN_TYPE> {
```

**After:**

```kotlin
class Db$ENTITY internal constructor() :
    DbTimestampedEntity(),
    Db$SERVICE_CAP$ENTITY_NAMEReplicatedView,  // added
    DbExposedEntity<$TOKEN_TYPE> {
```

Add `override` to properties that match the interface:

```kotlin
@Column
override var $field: $Type? = null  // add 'override'
```

### Entity Module Registration

Add view entity to `$ServiceMigratingEntitiesModule` (extends `AbstractEntitiesModule`):

```kotlin
object $ServiceMigratingEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        // ... existing entities (keep sorted alphabetically)
        Db$SERVICE_CAP$ENTITY_NAMEView::class,
    )
}
```

---

## Troubleshooting

| Error                       | Cause                     | Fix                                                         |
| --------------------------- | ------------------------- | ----------------------------------------------------------- |
| `DuplicateMappingException` | `@Entity(name)` collision | Use a unique entity name                                    |
| Incompatible override types | Wrong Id type             | Interface `id` must use `Id<out InterfaceName>` (covariant) |

## Validation Checklist

Before submitting:

- [ ] Interface extends `DbEntity` (and `DbExposedEntity<T>` if applicable)
- [ ] Interface `id` uses covariant type: `Id<out InterfaceName>`
- [ ] Interface only contains fields the service actually needs
- [ ] View entity has `@EntityListeners(ReadOnlyEntity::class)`
- [ ] View entity columns all have `updatable = false, insertable = false`
- [ ] View entity `@Entity(name)` is unique
- [ ] All join targets are already migrated (view entities must join to other view entities)
- [ ] Relationship annotations match the monolith (`@ManyToOne`, `@OneToOne`, etc.)
- [ ] Monolith entity implements the interface with `override` on matching fields
- [ ] View entity registered in entities module (sorted alphabetically)
- [ ] Test entity (`DbTestSetup$ENTITY`) created in testFixtures with factory
- [ ] Detekt passes on the migrating persistence project
- [ ] `bazel build --config=deplint //<service>/...` passes, if the service is listed in `ENFORCED_SERVICES`
      (`tools/dependency_linter/config.bzl`); see [fix-bazel](../../fix-bazel/SKILL.md)

## Related Playbooks

- [plan-refactor playbook](plan-refactor.md) — Planning the overall service extraction
- [migrating-entity playbook](migrating-entity.md) — Moving source-of-truth entities to the new service
- [guardrails playbook](guardrails.md) — Cross-cutting implementation rules for every extraction PR
