# Service Extraction Transaction Split Skill

Split transactions to decouple writes to a migrating entity from writes to other entities,
preparing each write for eventual replacement with a gRPC call (which must run outside a
transaction).

## Purpose

During service extraction, any code that **writes** (creates or updates) the migrating entity must be moved into its own isolated transaction, decoupled from writes to other entities. This is because the next step in the extraction pipeline is to convert that transaction into a gRPC call to the new service — and gRPC calls cannot run inside a database transaction.

Reads on the migrating entity do **not** need to change.

## Input Parameters

You require three inputs from the user:

| Parameter           | Description                                                             | Example                                                      |
| ------------------- | ----------------------------------------------------------------------- | ------------------------------------------------------------ |
| `$MIGRATING_ENTITY` | The DB entity being extracted to the new service                        | `DbBrandAccount`                                             |
| `$TARGET_CLASS`     | The migrating class in the migrating module where the write should live | `BrandAccountCRUDService`                                    |
| `$TARGET_METHOD`    | The fully-qualified method containing the transaction to split          | `BrandOnboardingService.maybeUpdatePrimaryReferrerOnAccount` |
| `$ADDITIONAL_NOTES` | Optional: any extra context about the migration                         | (free text)                                                  |

## Template Variables

Throughout this document, the following template variables are used:

- **`$SERVICE`** — lowercase service name (e.g., `brands`, `shipping`, `orders`)
- **`$SERVICE_CAPITALIZED`** — capitalized service name for class names (e.g., `Brands`, `Shipping`, `Orders`)
- **`$DOMAIN`** — package name (e.g., `com.faire.brands`)
- **`$ENTITY`** — entity name without the `Db` prefix (e.g., `BrandAccount`, `Shipment`)
- **`$MIGRATING_ENTITY`** — the full entity class name (e.g., `DbBrandAccount`)
- **`$TARGET_CLASS`** — the target migrating service (e.g., `BrandAccountCRUDService`)
- **`$TARGET_METHOD`** — the method to restructure (e.g., `BrandOnboardingService.maybeUpdatePrimaryReferrerOnAccount`)

## Step-by-Step Workflow

### Step 1: Review Reference Examples

The following real PRs illustrate the three cases and expected code patterns. To inspect the full diff of any example, run:

```bash
gh pr diff PR_NUMBER --repo faire/backend
```

---

#### Example A — PR #233237: `maybeUpdatePrimaryReferrerOnAccount` → `BrandAccountCRUDService` (**Case 2**)

**What it did:** Split `BrandInboundApplicationService.maybeUpdatePrimaryReferrerOnAccount` (which wrote to `DbBrandAccount`) out of a shared transaction in `BrandInboundApplicationService`.

**Case:** Case 2 — `DbBrandAccount` was written inside `transactor.callPrimary` alongside writes to other entities. The write was moved to `BrandAccountCRUDService.maybeUpdatePrimaryReferrerOnAccount`, called **after** the existing transaction block (no bridge return value needed).

**Key patterns:**

- A new view entity `DbBrandInboundApplicationViewById` was created in `brands-migrating-persistence` so the migrating module could read `DbBrandInboundApplication`.
- The monolith `DbBrandInboundApplication` was made to implement the new shared interface `DbBrandsBrandInboundApplication`.
- The new migrating method fetches all needed entities inside its own `transactor.callPrimary` block.
- `BrandAccountCRUDService` was injected into `BrandInboundApplicationService`; the old private `maybeUpdatePrimaryReferrerOnAccount(session, dbInbound)` call was removed and replaced with `brandAccountCRUDService.maybeUpdatePrimaryReferrerOnAccount(applicationToken)` outside the transaction.

---

#### Example B — PR #233812: `recordCatalogBuilder` → `BrandAccountCRUDService` (**Case 2 with bridge return value, going upstream**)

**What it did:** Moved `recordCatalogBuilder` (which wrote `catalogBuiltByUser` on `DbBrandAccount`) out of a chain of calls nested inside `transactor.callPrimary` in `ProductLifecycleStateChangeEventConsumer`.

**Case:** Case 2 with bridge return — The write was not directly in the top-level transaction; it was inside `transitionAndRecordCatalogBuilder`, which was called from inside the transaction. The fix required going **upstream**:

1. `BrandStateManager.onProductLifecycleUpdate` was changed to return `Boolean` (was `Unit`) to indicate whether a valid brand state transition occurred.
2. `transitionAndRecordCatalogBuilder` was renamed `tryTransition` and no longer calls `recordCatalogBuilder`.
3. In `ProductLifecycleStateChangeEventConsumer`, the result of the `transactor.callPrimary` block is captured; if `true`, `brandAccountCRUDService.recordCatalogBuilder(userToken, brandToken)` is called **after** the transaction.

**Key patterns:**

- A new view entity for `DbUser` (`DbUserViewById`) and `UserViewByIdQueries` were created so the migrating module could fetch the user.
- `BrandAccountCRUDService.recordCatalogBuilder(userToken, brandToken)` opens its own `transactor.callPrimary` block.
- `BrandAccountCRUDService` was injected into `ProductLifecycleStateChangeEventConsumer`; `BrandAccountService.recordCatalogBuilder(session, userToken, dbBrand)` was removed from the interface and implementation.

---

#### Example C — PR #236651: `updateBrandLead` / `DbBrandLead` → `BrandLeadCRUDService` (**Case 2 with bridge return value**)

**What it did:** Extracted the `DbBrandLead` write from `InternalBrandLeadService.updateBrandLead` into a new `RealBrandLeadCRUDService.updateBrandLead`, each in its own transaction.

**Case:** Case 2 with bridge return — The original transaction wrote to both `DbBrandLead` and conditionally to `DbBrandAccount`. These two writes were decoupled:

1. `BrandLeadCRUDService.updateBrandLead` was created with its own `transactor.callPrimary`, returning `Boolean` (whether `DbBrandAccount` should subsequently be updated).
2. In `InternalBrandLeadService.updateBrandLead`, the result (`shouldMarkAsInboundBrand`) is captured and used to conditionally run a second `transactor.callPrimary` for the `DbBrandAccount` write.

**Key patterns:**

- No new view entities were needed — this migration kept `BrandLeadCRUDService` in the monolith's `backend-brands` module (not yet in `brands-migrating`).
- The `Boolean` bridge return is used to gate follow-up transactional work.
- Guice binding `bind<BrandLeadCRUDService>().to<RealBrandLeadCRUDService>()` was added to `BackendBrandsModule`.

---

### Step 2: Analyze the Target Method

Read the source file for `$TARGET_METHOD`:

1. Find the method body using Grep/Glob tools.
2. Identify all `transactor.callPrimary { }` blocks
3. Locate every write to `$MIGRATING_ENTITY` — the write may include a `session.save(...)`, `session.update(...)` or `session.delete(...)` where the argument is of type `$MIGRATING_ENTITY` but not necessarily.
4. Note what other entity writes occur in the same transaction block(s).

### Step 3: Identify All Write Sites

For each write to `$MIGRATING_ENTITY` found in Step 2:

- Record its position relative to the `transactor { }` block boundaries.
- Note any local variables or prior computation that the write depends on.
- Note any subsequent code that depends on the write's result.

### Step 4: Determine Which Case Applies

Based on the position of `$MIGRATING_ENTITY` writes relative to other transactional work:

| Case       | Condition                                                                                                                                                                                          | Action                                                                                                                                                                                                                                                                                                                                                                                                               |
| ---------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Case 1** | Only `$MIGRATING_ENTITY` is being written to within the transaction                                                                                                                                | No restructuring needed. Migrate the method directly to `$TARGET_CLASS`.                                                                                                                                                                                                                                                                                                                                             |
| **Case 2** | Other entities are being written to within the same transaction as `$MIGRATING_ENTITY`. The method opens this transaction.                                                                         | Keep the other entity writes in a transaction, but call the new function from outside of the transaction. The new call may be placed before or after the existing transaction, or the existing transaction may need to be split in two with the call in the middle if a dependency exists.                                                                                                                           |
| **Case 3** | Other entities are being written to within the same transaction as `$MIGRATING_ENTITY`. The method is already inside a transaction (i.e. the method has a `WriteSession` as one of its arguments). | We need to find all places where a transaction is opened and this method is subsequently called. After that, carry out the same action as Case 2 for the places where a transaction is opened. **Find ALL callers — direct AND transitive.** Automated analysis can miss transitive callers. Guard clauses (e.g., `if (dbBrand != null)`) may mean some callers never execute the write path and don't need changes. |

**In all cases**: the new function call must **never** be inside a `transactor { }` block.

### Step 5: Create the New Function on the Migrating Service

Add a new method to `$TARGET_CLASS` (and its interface):

**Signature rules:**

- Accept `Token<T>`, primitive type arguments, or proto classes only — never `WriteSession`, `DbEntity` instances, or database session objects.
- Return a primitive type or proto class if the caller needs to gate a follow-up operation on whether work was done.

**Implementation rules:**

- Open its own `transactor.callPrimary { session -> ... }` block.
- Re-fetch all needed entities from the database inside that block (do not reuse entities fetched in the caller's transaction).
- For entities in the migrating module, use the existing queries in scope or add the appropriate queries. Do not import queries from outside of the migratin module.
- For entities in the monolith not yet accessible to the migrating module, create read-only view entities (see Step 8).

**Example (brands service):**

```kotlin
// Interface ($TARGET_CLASS in $SERVICE-migrating-api)
fun maybeUpdatePrimaryReferrerOnAccount(applicationToken: Token<BRAND_INBOUND_APPLICATION>)

// Implementation (Real$TARGET_CLASS in $SERVICE-migrating)
override fun maybeUpdatePrimaryReferrerOnAccount(applicationToken: Token<BRAND_INBOUND_APPLICATION>) {
    transactor.callPrimary { session ->
        val dbApplication = BrandInboundApplicationViewByIdQueries.findByToken(session, applicationToken)
        val dbBrandAccount = dbApplication.brandLead.brandAccount ?: return@callPrimary
        // ... update dbBrandAccount fields ...
        session.update(dbBrandAccount)
    }
}
```

### Step 6: Split/Restructure the Original Transaction

Apply the restructuring for the determined case:

**Case 1:**

```kotlin
// Before
transactor.callPrimary { session ->
    // writes to $MIGRATING_ENTITY
}

// After
$MIGRATING_SERVICE.$NEW_FUNCTION(token)
```

**Case 2:**

```kotlin
// Before
transactor.callPrimary { session ->
    // ... other entity writes ...
    // writes to $MIGRATING_ENTITY
}

// After
transactor.callPrimary { session ->
    // ... other entity writes only ...
}
$MIGRATING_SERVICE.$NEW_FUNCTION(token)
```

```kotlin
// Before
transactor.callPrimary { session ->
    // writes to $MIGRATING_ENTITY
    // ... other entity writes ...
}

// After
$MIGRATING_SERVICE.$NEW_FUNCTION(token)
transactor.callPrimary { session ->
    // ... other entity writes only ...
}
```

```kotlin
// Before
transactor.callPrimary { session ->
    // ... other entity writes that depend on $MIGRATING_ENTITY ...
    // writes to $MIGRATING_ENTITY
    // ... other entity writes that depend on $MIGRATING_ENTITY ...
}

// After
transactor.callPrimary { session ->
    // ... other entity writes that depend on $MIGRATING_ENTITY ...
}
$MIGRATING_SERVICE.$NEW_FUNCTION(token)
transactor.callPrimary { session ->
    // ... other entity writes that depend on $MIGRATING_ENTITY ...
}
```

**Case 3 — in middle:**

```kotlin
// Before
fun foo() {
  transactor.callPrimary { session ->
     bar(session, ...)
  }
}

fun bar(session: WriteSession, ...) {
    // writes to $MIGRATING_ENTITY
    // ... other entity writes ...
}

// After
fun foo() {
  $MIGRATING_SERVICE.$NEW_FUNCTION(token)
  transactor.callPrimary { session ->
     bar(session, ...)
  }
}

fun bar(session: WriteSession, ...) {
    // ... other entity writes ...
}
```

### Step 7: Add a Bridge if Needed

When the second `transactor { }` block (or a follow-up operation) should only run depending on what happened in the first transaction, use a return value:

```kotlin
// Migrating service returns Boolean
override fun updateEntity(token: Token<ENTITY>): Boolean {
    return transactor.callPrimary { session ->
        // ... update $MIGRATING_ENTITY ...
        someConditionThatDeterminesFollowUp
    }
}

// Caller
val shouldContinue = $MIGRATING_SERVICE.$NEW_FUNCTION(token)
if (shouldContinue) {
    transactor.callPrimary { session ->
        // follow-up writes to other entities
    }
}
```

Only add a return value when the caller genuinely needs to use it.

### Step 8: Create Read-Only View Entities or Add Fields to Existing Entities if Needed

If the new migrating function (in the `$SERVICE-migrating` module) needs to read an entity that is not yet accessible in that module, create a read-only view entity:

1. **Create a shared interface** in `$SERVICE-migrating-persistence/src/main/kotlin/com/faire/$DOMAIN/`:

   ```kotlin
   interface Db$SERVICE_CAPITALIZED$OTHER_ENTITY : DbEntity {
       val id: Id<Db$SERVICE_CAPITALIZED$OTHER_ENTITY>
       // only the fields actually read by the migrating function
   }
   ```

2. **Create the view entity** in `$SERVICE-migrating-persistence/src/main/kotlin/com/faire/$SERVICE/backend_views/`:
   (The actual path may be different depending on the service, put the entity in the correct path based on other replicated entities)

   ```kotlin
   @EntityListeners(ReadOnlyEntity::class)
   @YawnEntity
   @Entity(name = "${SERVICE}_$TABLE_NAME_view")
   @Table(name = "$TABLE_NAME")
   @TagProductArea(ProductArea.$SERVICE_AREA_MIGRATION)
   class Db$SERVICE_CAPITALIZED${OTHER_ENTITY}View : // could also be suffixed with ViewById depending on service patterns
       Db$SERVICE_CAPITALIZED$OTHER_ENTITY,
       DbTimestampedEntity() {
       // implement interface fields
   }
   ```

3. **Make the monolith entity implement the interface**:

   ```kotlin
   class Db$OTHER_ENTITY : Db$SERVICE_CAPITALIZED$OTHER_ENTITY, DbTimestampedEntity() {
       // existing fields now have `override` keyword
   }
   ```

4. **Register the view entity** in `$SERVICE_CAPITALIZED`MigratingEntitiesModule`.

5. **Create view queries** in `$SERVICE-migrating-persistence`:

   ```kotlin
   object Db$SERVICE_CAPITALIZED${OTHER_ENTITY}ViewQueries {
       fun findByToken(session: ReadSession, token: Token<TYPE>): Db$SERVICE_CAPITALIZED${OTHER_ENTITY}View {
           return session.find(Db$SERVICE_CAPITALIZED${OTHER_ENTITY}View::class.java, token) ?: error("Not found: $token")
       }
   }
   ```

Only create view entities for entities that are **not** the source of truth for the new service. Never create view entities for entities whose writes you are migrating — those are already accessible as migrating entities.

### Step 9: Update Dependencies

1. **Guice bindings**: If a new migrating service class was created, bind it in the module:

   ```kotlin
   bind<$TARGET_CLASS>().to<Real$TARGET_CLASS>()
   ```

2. **BUILD.bazel**: If the monolith class now depends on the migrating module's API, add the API target to
   `deps` of the monolith package's `BUILD.bazel`:

   ```python
   "//$SERVICE/$SERVICE-migrating/$SERVICE-feature-migrating/$SERVICE-feature-migrating-api/src/main/kotlin:<target>",
   ```

   Take `<target>` from the `name` in that `BUILD.bazel` (see `styleguide/bazel.md`).

   Keep dependencies sorted alphabetically within each block.

3. **Inject the migrating service**: Add constructor injection of `$TARGET_CLASS` to the class containing `$TARGET_METHOD`.

### Step 10: Validate

1. **Check diff size** (see Diff Size Guard section below).

2. **Compile**:

   ```bash
   bazel build //$AFFECTED_MODULE/...
   ```

3. **Lint**:

   ```bash
   bazel build //$AFFECTED_MODULE/...   # Bazel-owned modules — detekt targets there build, not test; see run-bazel
   ```

   Run detekt a second time if it fails — it auto-fixes some issues.

4. **Run affected tests**: Find integration tests and unit tests that call `$TARGET_METHOD` (or test the containing class) and run them:

   ```bash
   bazel test //$MODULE/...  --test_filter="com.faire.*.$TARGET_CLASS_NAME.*"
   ```

5. **Fix any failures** before submitting.

## Migrating Service Function Pattern (Quick Reference)

```kotlin
// ✅ Correct: Token-based, own transaction, re-fetches entities
override fun doMigratingEntityWrite(entityToken: Token<ENTITY_TYPE>): Unit {
    transactor.callPrimary { session ->
        val entity = MigratingEntityViewQueries.findByToken(session, entityToken)
        entity.someField = newValue
        session.update(entity)
    }
}

// ❌ Wrong: Takes WriteSession (couples to caller's transaction)
override fun doMigratingEntityWrite(session: WriteSession, entity: DbMigratingEntity) { ... }

// ❌ Wrong: Takes DB entity instance (can't be used as future gRPC arg)
override fun doMigratingEntityWrite(entity: DbMigratingEntity) { ... }

// ❌ Wrong: No own transaction (caller must wrap it)
override fun doMigratingEntityWrite(entityToken: Token<ENTITY_TYPE>) {
    val entity = someDao.find(entityToken)
    entity.someField = newValue
    // no session.update or transactor block
}
```

## Diff Size Guard

**Before committing**, check the total diff size:

```bash
git diff --stat HEAD
```

If the diff exceeds **400 lines**, **stop and do not commit**. Instead, tell the user:

> "The changes are $N lines, which exceeds the 400-line limit. I recommend splitting this into two PRs:
>
> - **PR 1**: Create the view entities and interfaces in `$SERVICE-migrating-persistence` (and make the monolith entities implement the new interfaces)
> - **PR 2**: Add the new method to `$TARGET_CLASS`, inject the migrating service into `$TARGET_CLASS_NAME`, and restructure the transaction in `$TARGET_METHOD`"

## Do's and Don'ts

### Do

- ✅ Keep the total diff under 400 lines
- ✅ Use token-based signatures for the new migrating function
- ✅ Open a new `transactor.callPrimary { }` block inside the migrating function
- ✅ Re-fetch all entities needed by the migrating function inside its own transaction
- ✅ Use a return value when the caller needs it in follow-up work
- ✅ Create read-only view entities (with `@EntityListeners(ReadOnlyEntity::class)`) for any monolith entities the migrating module needs to read
- ✅ Run relevant existing integration and unit tests after the change

### Don't

- ❌ Change any business logic — only restructure transaction boundaries
- ❌ Split transactions in methods other than `$TARGET_METHOD` (or that do not call `$TARGET_METHOD` in the callstack if Case 3)
- ❌ Make the new migrating function call inside a `transactor { }` block or within a function that passes a `WriteSession`
- ❌ Create writable (migrating) entities for entities that are not the source of truth for the new service — read-only interfaces/views only
- ❌ Pass `WriteSession`, `ReadSession`, or DB entity instances into the new migrating function
- ❌ Add `@Suppress` annotations
- ❌ Reference monolith service classes or queries from code within the migrating module

## Success Criteria

An implementation is complete when:

- ✅ A new method exists on `$TARGET_CLASS` with a token-based signature and its own `transactor.callPrimary { }` block
- ✅ The new migrating method is called **outside** any `transactor { }` block in `$TARGET_METHOD`
- ✅ No writes to `$MIGRATING_ENTITY` remain inside a `transactor { }` block in `$TARGET_METHOD`
- ✅ All read-only view entities needed by the migrating module are created with `@EntityListeners(ReadOnlyEntity::class)`
- ✅ The monolith entities implement the new shared interfaces
- ✅ Guice bindings and `BUILD.bazel` deps are updated
- ✅ `bazel build` passes for all affected modules
- ✅ `detekt` passes for all affected modules, including the type-resolution targets (see `fix-detekt`)
- ✅ Existing integration and unit tests for `$TARGET_METHOD` pass
- ✅ Total diff is under 400 lines

## Common Pitfalls

- ❌ **Forgetting to re-fetch entities**: The migrating function runs in a separate transaction — it cannot reuse entity objects from the caller's transaction (they may be stale or detached).
- ❌ **Leaking the session**: Never store or return a `WriteSession` or `ReadSession` from the migrating function.
- ❌ **CRUD call still inside a transaction**: This is the single most common error. After restructuring, verify the new CRUD service call is not nested inside ANY `transactor { }` block — including parent methods that may wrap it. Example of the error:

  ```kotlin
  // ❌ WRONG: CRUD call nested inside transactor block
  transactor.callPrimary { session ->
      brandAccountCRUDService.assignExperience(brandToken, exp) // STILL IN TXN!
  }

  // ✅ CORRECT: CRUD call outside
  transactor.callPrimary { session -> /* other writes */ }
  brandAccountCRUDService.assignExperience(brandToken, exp)
  ```

- ❌ **Double-write from partial migration**: When moving a write to a CRUD service, you must also remove the original write path in the same or immediately following PR. Leaving both paths active causes the entity to be written twice.
- ❌ **Missing `@EntityListeners(ReadOnlyEntity::class)`**: Every view entity created for cross-module reads must have this annotation to prevent accidental writes.
- ❌ **Not registering the view entity**: New view entities must be added to `$SERVICE_CAPITALIZED`MigratingEntitiesModule` or the module's entity list.
- ❌ **Sorted dependencies**: When adding entries to `deps` in a `BUILD.bazel`, keep them sorted alphabetically.

## Lessons from Extraction PRs

### Atomicity Loss Is Explicitly Accepted

Transaction splitting intentionally trades atomicity for service boundary decoupling.
Partial-write states are acceptable because operations are individually idempotent or
retryable. In every PR where reviewers flagged atomicity concerns from transaction splits,
the response was "This is expected."

### Deep Nesting Requires Upstream Signature Changes

When the write to `$MIGRATING_ENTITY` is N levels deep in the call stack, you may need to
change return types at each intermediate level. For example, if the chain is
Consumer -> transactor -> StateManager -> transitionAndRecord -> recordEntity (4 levels
deep), the fix requires changing intermediate methods' return types from `Unit` to `Boolean`
so the top-level caller can conditionally invoke the CRUD service outside the transaction.

### Heavily Interleaved Writes May Need Prerequisite Refactoring

Some methods CANNOT be split directly due to heavily interleaved reads and writes across
entity boundaries. When you encounter a method where reads and writes to the migrating
entity are deeply interspersed with reads and writes to other entities, the prerequisite
is to move the interleaved logic to the new service first, then split.

## Time-of-Check to Time-of-Use Race Conditions

Splitting check-then-write patterns across transactions creates a time-of-check-time-of-use race window.
When you split a null-check and an assignment into separate transactions, another concurrent writer can change state between the check and the write.

```kotlin
// BEFORE (atomic)
transactor.callPrimary { session ->
    val dbLead = findLead(session, token)
    if (dbLead.brandAccount == null) {
        dbLead.brandAccount = matchingAccount
    }
}

// AFTER (Time-of-Check to Time-of-Use Race risk)
val account = transactor.callPrimary { session ->
    val dbLead = findLead(session, token)
    if (dbLead.brandAccount == null) matchingAccount else null
}
if (account != null) {
    crudService.linkToBrandAccount(token, account)
    // RACE: another writer could link a different account between txn 1 and here
}
```

For each split, assess: How frequent is concurrent access to this entity? How severe is the
race outcome? Can the operation self-heal on retry?

## Side Effects of Transaction Splits

**Replication event multiplication**: Splitting 1 transaction into N smaller transactions
causes N× replication events because each commit triggers its own `PublishableEntity` event.
This is acceptable for low-frequency operations but may need event deduplication for
high-frequency paths.

## Related Playbooks

- [plan-refactor playbook](plan-refactor.md) — Planning the overall service extraction
- [migrating-entity playbook](migrating-entity.md) — Moving SOT entities to the new service
- [replicated-view playbook](replicated-view.md) — Creating read-only view entities
- [guardrails playbook](guardrails.md) — Cross-cutting implementation rules for every extraction PR
- [dark-reads playbook](dark-reads.md) — Shadow read verification after transaction splits
