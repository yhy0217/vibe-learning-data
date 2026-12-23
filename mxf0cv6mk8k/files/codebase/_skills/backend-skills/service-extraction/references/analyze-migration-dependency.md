# Service Extraction: Analyze Migration Dependencies Skill

Analyze what needs to be migrated when moving a specific API endpoint, Task, Job, or Service class
to a target service module (e.g., `shipping-migrating`). Produces a dependency report AND a
concrete refactoring strategy — identifying clean moves, abstract class patterns, and service splits.

**IMPORTANT**: Always specify the target service (e.g., "brands", "shipping", "catalogs") so the
analyzer can check what's already available vs what needs migration.

## Purpose

This skill performs deep dependency analysis and generates an **actionable migration plan** showing:

- What the endpoint/job/task does (summary)
- Movability classification for every dependency (clean move / abstract pattern / service split)
- Database entities to migrate (replicated vs migrating, with required fields)
- Entity field gaps — fields accessed via monolith-specific patterns that need adding to replicated views
- Service classes to migrate, with identification of which need splitting
- The exact sequence: migrate X before Y before Z
- Refactoring strategy — where abstract classes, concrete implementations, and bindings go
- Copy-paste commands for entity migrations

**Scope**: This skill focuses on **code migration analysis** — identifying which classes, entities,
and services need to move, and **how** they should be restructured.

**Important**: For API classes, specify the **specific endpoint method**
(e.g., `BrandLoyaltyApi.getCurrentProgramStatus`) rather than the entire API class, since endpoints are
typically migrated incrementally and may have different dependencies.

## Usage

When starting a service extraction migration, use this skill to generate a comprehensive dependency
report before making any code changes.

**Format**: `Analyze dependencies for [ClassName.methodName] migrating to [service] service`

### Required Information

- **Source**: The API method, Task, Job, or Service class to analyze
- **Target service**: The service you're migrating to (e.g., brands, shipping, catalogs)

### Granularity

- **API endpoints**: Specify method name (e.g., `ApiClass.methodName`) for precise analysis
- **Tasks/Jobs**: Analyze the entire Task or Job class
- **Service classes**: Analyze the entire Service class

## Workflow

### Phase 1: Context Gathering

1. **Read architecture documents** for the target service.

   - For <service>: `<service>/src/main/resources/*.md`
   - Identify read-only vs read-write tables
   - Identify what's explicitly out of scope
   - Note data access constraints (e.g., "addresses passed in request or fetched via RPC")

2. **Read the source class** — understand what it does, its constructor dependencies, and method calls.

3. **Trace the full dependency graph** — for each dependency, recursively find its dependencies.
   Stop at classes in `core` modules and classes already in the target module.

### Phase 2: Dependency Classification

For each dependency, classify it into one of these categories:

#### Category A: Clean Move

The dependency has no monolith-specific sub-dependencies and can move directly to the target module.

**Indicators:**

- Entity with only core framework dependencies (persistence, logging, etc.)
- Queries object with only core Yawn/Hibernate dependencies
- Service whose constructor dependencies are all either already in the target module or are themselves clean moves
- Interface already in the target module's API subproject

**Example from practice:** `DbShipmentTrackerAssociation` and `ShipmentTrackerAssociationQueries`
had only core persistence dependencies → clean move to `shipping-migrating-persistence`.

#### Category B: Abstract Class Pattern

The dependency has service-specific implementations that differ between monolith and target service.
The shared logic goes in an abstract class in the migrating module; concrete implementations go in
each service module.

**Indicators:**

- **Write operations on different entity classes**: The monolith writes via `DbFoo` (in
  `backend-*-persistence`) while the target service writes via `DbServiceFoo` (in `service/`).
  Neither entity is accessible from the migrating module.
- **Different service clients**: The monolith uses an RPC client (e.g., `BackendShipmentTrackingService`)
  while the target service calls the underlying service directly (e.g., `ShipmentTrackingServiceFactory`).
- **Different data access patterns**: The monolith reads from `FooQueries` (with Hibernate joins)
  while the target service reads from `MigratingFooViewQueries` (replicated view). When the read
  pattern is identical, this is a clean move; when it differs (e.g., writes), it needs abstraction.

**What to put in the abstract class:**

- All shared logic (the algorithm, control flow, logging, error handling)
- Dependencies available in the migrating module (replicated view queries, core framework)

**What to make abstract methods:**

- Write operations that target different entities per service
- Service calls that use different clients per service
- Keep abstract methods minimal — one per genuinely different operation

**Example from practice:** `UpdateOrderShipmentJobHandler` needed:

- `updateTrackerCreationFailedAt(session, token, dateTime)` — monolith writes to `DbShipment`,
  shipping writes to `DbShippingShipment`
- `getShipmentTracker(carrier, trackerId)` — monolith uses `BackendShipmentTrackingService`
  (RPC client), shipping uses `ShipmentTrackingServiceFactory` (direct)
- `getOrCreateShipmentTracker(data, carrier)` — same split as above

#### Category C: Service Split

Only a subset of the class's functionality is needed for the migration, and the rest has
monolith-specific dependencies that can't move. Extract the movable subset into a new class
in the migrating module.

**Indicators:**

- The migrating code calls only 1-2 methods of a larger service
- Those methods' dependencies can move, but other methods on the service cannot
- The remaining methods depend on monolith-only classes (e.g., `BrandOrderShipmentCreator`,
  `ShipmentStateMachine`)

**Strategy:**

1. Create a new focused class in the migrating module with only the needed methods
2. Have the original service delegate to the new class for those methods
3. Leave the non-movable methods in the original service

**Example from practice:** `MultiParcelShipmentService` had 3 methods. Only
`lookupAndPersistAssociatedTrackingCodes` and `getAssociatedTrackingCodes` were needed.
`createMissingShipmentsForAssociatedCodes` depended on `BrandOrderShipmentCreator` (monolith-only).
→ Created `MultiParcelShipmentAssociatedShipmentLookupService` in `shipping-migrating` with the
two movable methods. `RealMultiParcelShipmentService` now delegates to it.

#### Category D: Already Available

The dependency already exists in the target module or a module it depends on.

**Check these locations:**

- `{service}-migrating-api/` — interfaces, data classes
- `{service}-migrating-persistence/` — entities, queries
- `{service}-migrating/` — implementations
- `core/` modules — framework classes

### Phase 3: Entity Field Gap Analysis

When migrating code that accesses entity data, check whether the **replicated view** in the target
module has all the fields the code needs. Monolith code often accesses data through patterns that
won't work in the migrating module:

#### Pattern 1: Hibernate Join Navigation

```kotlin
// Monolith: navigates a Hibernate @ManyToOne join
dbShipment.returnOrder != null
```

**Fix**: Check if the replicated view has a token field (e.g., `returnOrderToken`). If so, use
`dbShipmentView.returnOrderToken != null`. If not, add the token field to the replicated view.

#### Pattern 2: Extension Functions with Session Queries

```kotlin
// Monolith: extension function that queries related entities
dbShipment.getOriginCountry(session)  // navigates brand order → ship-from address → country
```

**Fix**: Add the needed field to the replicated view (e.g., `originAddressToken` on
`DbShipmentReplicatedView`), then use a direct query in the migrated code:
`dbShipmentView.originAddressToken?.let { ShippingAddressQueries.findByTokenOrNull(session, it)?.country }`

Also check: does the monolith entity's field need `override` added after you add it to the base class?

#### Pattern 3: Missing Write Fields

```kotlin
// Monolith: writes a field that exists on DbShipment but not DbShippingShipment
dbShipment.trackerCreationFailedAt = clock.currentDateTime()
```

**Fix**: Add the field to the target service's writable entity (e.g., `DbShippingShipment`).

#### How to detect gaps

1. List every field/method accessed on the entity in the source code
2. Check which are available on the replicated view vs only on the monolith entity
3. For each gap: determine if it should be added to the replicated view (reads) or the writable entity (writes)
4. Check related entities referenced via joins — are they available as token fields?

### Phase 4: Architecture Constraint Checking

Consult the service architecture document to validate your plan:

1. **Table access**: For each entity you plan to use, verify the target service has read or
   read-write access to that table
2. **Out-of-scope functionality**: Check if any dependency falls into explicitly out-of-scope
   areas (e.g., "brand order state transitions are NOT owned by shipping")
3. **Communication patterns**: Verify that cross-service communication uses the documented
   pattern (e.g., events, RPCs) rather than direct database writes
4. **RPC vs direct**: If the monolith calls something via RPC that the target service owns
   directly, the target service should call it directly (Category B pattern)

## Output Format

The skill generates a structured, action-oriented report:

````text
# Migration Analysis: [ClassName]
**Target**: [service]-migrating
**Architecture docs**: [path to architecture documents]

## Summary
Brief 1-2 sentence description of what the class does.

## Architecture Constraints
- [table] — [read-only / read-write / not accessible]
- Key constraint: [e.g., "brand order state transitions handled async via events"]

## Dependency Analysis

### Clean Moves (Category A)
Dependencies that can move directly. List in dependency order (move earlier rows first).
| Dependency | Current Location | Target Module | Notes |
|---|---|---|---|
| [entity/queries/service] | [current module] | [target module] | [why it's a clean move] |

### Abstract Class Patterns Needed (Category B)
Operations where the monolith and target service use different implementations.
Each row becomes a `protected abstract fun` on the abstract class.
| Operation | Why It Differs | Monolith Implementation | Service Implementation | Abstract Method Signature |
|---|---|---|---|---|
| [describe the operation] | [e.g., writes to different entity, uses RPC vs direct] | [monolith class/pattern] | [service class/pattern] | [proposed method signature] |

### Service Splits Needed (Category C)
Classes where only a subset of methods can move. For each: which methods move, which stay, and why.
| Original Class | Methods to Extract | Methods That Stay (and why) | Proposed New Class |
|---|---|---|---|
| [class name] | [movable methods] | [unmovable methods — list blocking dependency] | [new class name] |

### Already Available (Category D)
Dependencies that already exist in the target module — no work needed.
- ✅ [ClassName] — [module location]

### Entity Field Gaps
Fields the migrating code accesses that don't exist on the target module's entity/view.
| Target Entity | Field Needed | Currently Exists On | Access Type | Fix |
|---|---|---|---|---|
| [replicated view or writable entity] | [field name] | [monolith entity] | Read / Write | [add to base class + override / add to writable entity] |

### External Dependencies
Framework and settings dependencies — verify each is available in the target module's dependency graph. Do not include already-available dependencies
- [Dependency]: [where it comes from]

## Migration Plan (ordered)

Present each step with the specific classes and files from the analysis. Follow this ordering:

### Step 1: Entity Field Additions
For each entry in the Entity Field Gaps table:
- **Read fields**: Add the field to the `@MappedSuperclass` replicated view. Add `override` to
  every subclass that already declares the same field. Check all subclasses — not just the obvious
  ones.
- **Write fields**: Add the field to the target service's writable entity only (not the base class),
  since only that entity needs to write it.

### Step 2: Clean Moves — Entities, Queries, and Services (Category A)
For each Category A dependency, list the move in dependency order (entities before queries before
services that use them):
1. Move entity to `{service}-migrating-persistence`
2. Move its queries object alongside it
3. Register entity in the migrating entities module; remove from the monolith entities module
4. Move service implementations that only depend on already-migrated classes

Since package names are preserved, existing import statements in the monolith continue to resolve
(the monolith depends on the migrating module transitively). Verify with compilation.

### Step 3: Service Splits (Category C)
For each Category C dependency:
1. Create a new class in the migrating module containing only the extractable methods
2. The new class uses migrating-module dependencies (replicated view queries, moved entities, etc.)
3. Update the original service to inject the new class and delegate the extracted methods to it
4. Update callers that only used the extracted methods to inject the new class directly
5. When locating callers of methods being extracted, grep the **method names** being moved (and
   mocks of the source service) — do not trust a plan's "sole caller" / "only AdminXApi injects
   this" claim, and do not stop after checking only the documented primary API entrypoint.
   Sibling services in the same package often call the method directly and must be rewired in the
   same change.

### Step 4: Abstract Class + Concrete Implementations (Category B)
For each class that has Category B dependencies:
1. Create an abstract class in the migrating module with all shared logic
   - Constructor accepts only dependencies available in the migrating module
   - Each Category B operation becomes a `protected abstract fun`
   - All other logic (reads via replicated views, framework calls, etc.) stays concrete
2. Slim down the monolith's existing class to extend the abstract class
   - Implements abstract methods using monolith-specific dependencies
   - Remove all logic that moved to the abstract class
3. Create a new concrete class in the target service module
   - Implements abstract methods using service-specific dependencies
4. Register the new concrete class in the target service's job/action module

### Step 5: Guice Bindings and Module Registration
- List bindings to add (target service module)
- List bindings to update (monolith module, if implementations changed)
- List bindings to remove (if a dependency moved entirely)
- For job handlers: register the queue in the target service's jobs module with matching config
  (queue name, priority, consumers, max attempts)

### Step 6: Test Updates
- Unit/component tests for extracted logic should move to the migrating module's test source set
- Tests that exercise monolith-specific behavior (e.g., `createMissingShipments` using
  `BrandOrderShipmentCreator`) stay in the monolith
- Integration tests may need to change which class they inject (the new class vs the old interface)
- Tests that mock static query objects need to mock the migrating-module versions

## Compilation Commands
```bash
# Bazel-owned modules — build the affected targets to confirm compilation
bazel build //{service}/... //backend/backend-{module}/...
```
````

## Implementation Details

### How to Trace Dependencies

1. **Constructor injection**: Read the class constructor — every `@Inject` parameter is a dependency
2. **Static object calls**: Grep for `FooQueries.` or `FooObject.` calls in the method body
3. **Extension functions**: Grep for imported extensions (e.g., `import com.faire.shipments.getOriginCountry`)
4. **Transitive dependencies**: For each dependency that needs to move, repeat the analysis

### How to Classify Write vs Read Access

- **Read access**: `Queries.findByToken()`, `Queries.findByTokenOrNull()`, property access on entities
  loaded in `callReplicaReadOnly` or `callPrimaryReadOnly`
- **Write access**: `session.update(entity)`, `session.save(entity)`, property mutation on entities
  loaded in `callPrimary`

Write access that targets a monolith-only entity class is the primary trigger for Category B.

### How to Detect Service Split Candidates

1. List all methods called on the dependency from the migrating code
2. For each method, check if its implementation can move (apply Category A/B/D analysis)
3. If some methods can move and others can't → Category C (service split)
4. Name the new class after the subset of functionality being extracted

### Architecture Document Locations

| Service   | Doc Path                            |
| --------- | ----------------------------------- |
| <service> | `<service>/src/main/resources/*.md` |

## Examples

### Analyze a Job Handler

```text
Analyze dependencies for UpdateOrderShipmentJobHandler migrating to shipping service
```

### Analyze a specific API endpoint method

```text
Analyze dependencies for BrandLoyaltyApi.getCurrentProgramStatus migrating to brands service
```

```text
Analyze dependencies for BrandLoyaltyApi.markEnrollmentAsViewed migrating to brands service
```

### Analyze a Job

```text
Analyze dependencies for TopShopProgramEnrollmentJob migrating to brands service
```

### Analyze a Task

```text
Analyze dependencies for RecordBrandPrimaryCategoriesTask migrating to brands service
```

### Analyze a Service class

```text
Analyze dependencies for TopShopEligibilityService migrating to brands service
```

### Different target service

```text
Analyze dependencies for ShipmentTrackingApi.getStatus migrating to shipping service
```

## Field-Level Tracking

The skill tracks **which fields** are accessed from each entity, not just that the entity is used. This is critical for:

### Replicated Views

For read-only entities, you often don't need all fields - just the ones actually accessed. For example:

- If code only reads `entity.id`, `entity.token`, and `entity.status`
- The replicated view interface only needs those 3 fields
- No need to include 20+ other fields that aren't accessed

### Transitive Dependencies

If an entity references another entity via relationship annotations:

```kotlin
@OneToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "brand_id")
var brand: DbBrand
```

Then both entities are dependencies:

- **Primary entity**: The one directly used in your code
- **Joined entity**: The one referenced via the relationship (e.g., `DbBrand`)

The skill will report both and track field access through the relationship chain (e.g., `entity.brand.token`).

## Notes

- This skill only produces analyzes code and produces reports
- Use this BEFORE starting migration work to get an action plan
- **Always specify target service**: Required to check what's already migrated and read the architecture doc
- **For API classes**: Always specify the method, not the whole class
- **Category B is the key insight**: The difference between a simple move and a complex refactor
  is whether write operations target different entity classes per service
- **Entity field gaps are easy to miss**: Always compare field access against the replicated view,
  not the monolith entity
- **Check `override` cascading**: When adding a field to a `@MappedSuperclass`, every subclass
  that already declares that field needs `override` added
