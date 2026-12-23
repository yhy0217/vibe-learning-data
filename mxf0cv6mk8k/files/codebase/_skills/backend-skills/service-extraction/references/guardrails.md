# Service Extraction Guardrails

At Faire, we extract subdomains from the backend monolith into new services. These services
live as top-level modules in the same repository (e.g., `:shipping`, `:crm`, `:catalogs`,
`:brands`). During Phase 1, services share the monolith MySQL database while migrating
business logic. Phase 2 (later) migrates data to separate databases.

## When to use

- **Alongside another playbook**: Load this when you are already using
  [migrating-entity playbook](migrating-entity.md), [replicated-view playbook](replicated-view.md),
  [transaction-split playbook](transaction-split.md), [dark-reads playbook](dark-reads.md),
  [plan-refactor playbook](plan-refactor.md), or [shared-dataloaders playbook](shared-dataloaders.md). The task-specific
  playbook tells you _how_; this checklist tells you what constraints to verify.
- **Reviewing**: Load this when reviewing any PR that touches a `-migrating` module, a
  source-of-truth setting, event replication, or dark read infrastructure.
- **Not a workflow**: This file is a reference checklist — it does not prescribe an ordered
  sequence of implementation steps. For planning, see [plan-refactor playbook](plan-refactor.md).

## Boundaries (not in scope)

- Step-by-step entity migration — see [migrating-entity playbook](migrating-entity.md) and
  [replicated-view playbook](replicated-view.md).
- Transaction splitting implementation — see [transaction-split playbook](transaction-split.md).
- Dark read implementation — see [dark-reads playbook](dark-reads.md).
- Planning and scoping — see [plan-refactor playbook](plan-refactor.md).
- Dependency analysis — see [analyze-migration-dependency playbook](analyze-migration-dependency.md).

## Entity Migration Guardrails

- **Denormalize before moving**: All `@JoinColumn`/`@ManyToOne` references to monolith entities
  must be replaced with `Token<>` columns before an entity can move to `-migrating-persistence`
- **View entity columns**: Every `@Column` on a replicated view entity must include
  `updatable = false, insertable = false`
- **Register in 3 places**: Every migrated entity needs `entityTokenTypes` + `entities` +
  `PublishableEntityModule` (if publishable) in `MigratingEntitiesModule`
- **Delete legacy class**: When moving an entity, delete the original in the same PR — two
  classes with the same FQN cause non-deterministic runtime behavior
- **Rewire both sides**: After moving, change **both** `targetEntity` AND the field type on
  `@ManyToOne` relationships to view classes — changing only one causes `ClassCastException`
- **Relationship ownership**: Cross-service association tables belong in the domain that owns
  the relationship, using token columns only (no `@ManyToOne`)

## Source-of-Truth Routing

Source-of-truth routing is needed when write ownership for an entity is migrated
**incrementally** — e.g., rolling out per-brand via a `FeatureToggleSetting`. Skip this
section when the entity's writes move atomically in a single deploy (no gradual rollout).

### Setup

Use a `FeatureToggleSetting` per entity family to control which service owns writes:

```kotlin
@Singleton
internal class RealBrandCustomerSourceOfTruthChecker @Inject constructor(
    serviceName: ServiceName,
    private val settings: Settings,
) : BrandCustomerSourceOfTruthChecker {
    private val isCurrentlyInCrmService = serviceName.serviceName == "crm"

    override fun isSourceOfTruth(brandToken: Token<BRAND>): Boolean {
        val featureEnabled = settings.get(
            brandToken,
            CRM_SERVICE_AS_SOURCE_OF_TRUTH_FOR_BRAND_CUSTOMERS_260126,
        )
        return isCurrentlyInCrmService == featureEnabled
    }
}
```

Register a `PrePublishEventFilter` to suppress events from the non-authoritative service:

```kotlin
@Singleton
class CrmMigratingPrePublishEventFilter @Inject constructor(
    private val sotChecker: BrandCustomerSourceOfTruthChecker,
) : PublishableEntityPrePublishEventFilter {
    override fun allowPublish(entity: PublishableEntity<*>): Boolean {
        if (entity !is DbCrmMigratingReplicatedEntity<*>) return true
        return sotChecker.isSourceOfTruth(entity.getNonNullableBrandToken())
    }
}
```

### Rules

- Related entities that move together (e.g., brand customers + CRM tags) share the same
  source-of-truth flag
- Default test value for source-of-truth settings must be `false` — enabling before in-memory
  fakes match production logic breaks downstream service tests
- Migrated jobs must check BOTH a feature flag AND `isCurrentlyInService` — otherwise the job
  runs in both services during the transition
- Setting checks belong in the client class, not at every individual call site

## Event Replication

1. Gate every new event consumer behind a setting
2. Entity listeners that fire during event consumption must also be gated behind the
   source-of-truth setting
3. Event stream names must match event class names
4. New fields on existing events must be nullable initially
5. Don't include `createdAt`/`updatedAt` if the receiving service sets them
6. Use `source_version` column for out-of-order events
7. In shared DB, prefer **steady-state deterministic** handling — derive state from current
   entity, not before/after diffs. This avoids the problem where the consumer reads the
   already-updated shared table and sees no diff.
8. Transaction splits multiply events (N transactions = N x events per commit)

```kotlin
// Event consumer with source-of-truth gating
@Singleton
internal class BackendBrandCustomerReplicationEventConsumer @Inject constructor(
    private val sotChecker: BrandCustomerSourceOfTruthChecker,
) : BatchReplicatedExposedEntityEventConsumer<...>() {
    override fun shouldConsume(event: BrandCustomerEvent): Boolean {
        return !sotChecker.isSourceOfTruth(event.brandToken)
    }
}
```

## Dark/Shadow Reads

For step-by-step implementation, see [dark reads](dark-reads.md).

Per-operation lifecycle: `BACKEND_MONOLITH` -> `DARK_READ` -> `RPC`

### Guardrails

- **Write operations CANNOT use dark reads** — dark reads execute both paths causing
  double-writes. For mutations, go directly to RPC with percentage rollout starting at 10%.
- **Don't call external APIs during dark reads** (EasyPost, Stripe, etc.) — this causes
  duplicate side effects like double-uploading documents or double-purchasing shipments.
- Financial fields require payouts SME review
- Before converting a dark read to RPC, confirm the mismatch rate has been **at or near 0%
  for at least 2 consecutive weeks** in the Datadog dark-read comparison dashboard

## Ownership Verification

Every RPC action in the extracted service must verify the caller has permission to access the
entity. The monolith's session-based authorization does not automatically apply to
service-to-service calls.

Create a centralized verifier for the service:

```kotlin
@Singleton
class MyServiceOwnershipVerifier @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
) {
    fun verifyOwnership(ownerToken: Token<BRAND>) {
        val sessionData = sessionDataProvider.get() ?: throw unauthorized()
        if (sessionData.isUserOf(ownerToken)) return
        capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(...)
    }
}
```

- Every RPC action must call the verifier
- Test positive AND negative ownership cases
- For entities with multiple possible owner types (e.g., brand vs retailer), store the owner
  identifier and type on the entity so the verifier can dispatch appropriately
- **Preserve the exact auth check when migrating endpoints**: Keep the monolith's authorization
  check unchanged in the shared API helper. `checkEmployeeOrUserOf`, `checkUserOfBrand`, and
  `checkUserOfRetailer` have different scopes — e.g., `checkUserOfRetailer` rejects employees
  acting on behalf of a retailer. If an auth change is intentional, cover the new path with tests.
  Pre-existing odd or weak auth is preserved as-is during a pure migration and flagged in a
  follow-up ticket — not silently "fixed" — so the migration diff stays minimal and reviewable.
  This is a concrete instance of the "Match behaviour 1:1" rule.

## Replication Timing

After transaction splitting, async calls may complete before entities are replicated back.
**Invisible in tests (synchronous), real in production.**

- Use tokens returned from the API response, not DB queries after a remote write
- When writes are routed through the new service, the monolith's caches (e.g.,
  `BrandCustomerCountCache`) are not automatically invalidated — handle cache invalidation
  explicitly after the remote call returns
- When a caller creates data and immediately needs it in a subsequent cross-service call
  (e.g., creating a shipping address then proceeding to checkout), the data may not yet be
  replicated. In these cases, pass the data directly or fall back to a monolith RPC that
  reads from the authoritative source.

## Shared DB Phase 1 Rules

During Phase 1, both services share the monolith MySQL database:

- Database-level user permissions enforce write boundaries per table
- `DbServiceMigratingEntity` pattern enforces write protection via settings
- Hibernate listeners for migrated entities must be moved to `-migrating` and bound in **BOTH**
  services. Listeners in the monolith will NOT fire when the new service writes to the same
  entity via the shared database.
- **Bind service-specific impls in service-only modules, not in shared `-migrating` modules**:
  When a class in a shared `-migrating` module needs a service-specific interface impl, install
  that binding in a service-only bindings module (e.g., `BrandsReferralsServiceBindingsModule`,
  installed only from the service's Guice root), **not** in the shared `-migrating` module.
  The monolith already provides its own impl; adding a binding in the shared module causes a
  `DuplicateBindingException` on the monolith side. Session-scoped methods unreachable in the
  service context should `error()` — fail loud — not return a "safe" fallback.
- **Provision secrets before wiring eager-singleton modules** _(human handoff — requires changes
  in the separate `platform-configs` repo)_: Config modules that inject secrets via
  `@Singleton @Provides` (e.g., `PortkeyModule` reading `PORTKEY_API_KEY`) read values
  **eagerly at boot**, not at first use. Before adding such a module, ask a human to provision
  the secret in **every** env in the **`platform-configs`** repo under
  `infra/terraform/brand/<service>/configs/{staging,staging2,production,prerelease}/secret-config-vars.yaml`
  and apply via Spacelift **first** — a missing secret boot-crashes the service.
- **Authorize the caller at the mesh level, not just in code**: `@ServiceSession(allowedServices
= [...])` only allowlists at the application layer. The first time an upstream service calls a
  newly-extracted (or any) downstream service's RPC/internal API, the caller must also be added
  to the downstream service's `upstream_services` in **`platform-configs`**
  (`infra/terraform/**/<downstream-service>/app.tf`), applied via Spacelift — otherwise calls
  fail at the network layer even though the code and `allowedServices` are correct. If the
  caller already has any other existing RPC/internal API call to this same downstream service,
  it's already authorized and this step is a no-op. See `internal-api-client` Step 3.5
  (monolith-hosted internal APIs) or [create-rpc-endpoint](../../create-rpc-endpoint/SKILL.md) (proto-based RPCs between service
  modules) for the full human-handoff workflow.
- **Shared calculator `*.DataLoader` seams**: when a class in `:core` is shared between the
  monolith and an extracted service via a nested `interface DataLoader`, the per-service
  implementations must only fetch data. Precedence chains, defaulting, flag reads, and eligibility
  predicates belong in a pure resolver in `:core`, not duplicated in both loaders. Load
  [shared dataloaders](shared-dataloaders.md) before writing or reviewing one.
- **Match behaviour 1:1 between services. Do NOT change functionality as it moves.**
- Factories create, CRUD services update — update operations belong at the migrating service
  boundary

## Code Movement

- Before moving a class to `-migrating`, remove its dependencies on other domains FIRST:
  extract data fetching parameters, push entity resolution to the API/caller layer, replace
  entity references with tokens or pre-resolved data classes, then move
- After moving, verify `internal` classes are still visible from their original callers —
  `internal` is module-scoped in Kotlin, so a class moved to a different module becomes
  invisible to the original module
- If the migrating entity has lifecycle states (e.g., `PENDING` -> `ACTIVE` -> `COMPLETED`)
  AND state transitions trigger cross-service side effects (sending events, updating other
  services' data, triggering jobs), add a formal state machine BEFORE extraction. See
  `ShipmentStateMachine` for the pattern. Skip for entities with simple status fields that
  don't trigger cross-service actions.
- **Copy all locale files and remove from monolith when moving strings**: When moving user-facing
  strings to a `-migrating` module, copy ALL locale files (`strings_en.properties`,
  `strings_de.properties`, `strings_fr.properties`, etc.) — not just the English file — and
  remove the moved strings from the monolith's corresponding locale files. CI does **not** catch
  missing non-English locales, so omitting this step ships untranslated text silently.

## PR Decomposition

Decompose extraction work into separate, focused PRs:

1. **Setting PR**: Just the new `FeatureToggleSetting`
2. **Infrastructure PR**: Entity module, `MigratingEntity` interface, `SourceChecker`,
   `PrePublishEventFilter`
3. **View entity PR**: Replicated view interfaces + view entity classes + monolith implements
4. **Logic migration PR**: Shared code moved to `-migrating` module
5. **Routing PR**: Gated write routing through the new service
6. **Staging enablement PR**: Setting values for staging

Keep each PR under 400 lines. Clearly separate refactoring from behavior changes.

## Test Infrastructure

- Tests in the extracted service must create data through `ServiceEventFixture.createX()`,
  never through direct `Factory.create()` calls. Direct factory calls bypass event replication
  and leave test state inconsistent with production behavior.
- In-memory fakes used for source-of-truth testing must faithfully replicate production field
  transformations (e.g., `nullIfBlank`, `trim`). Missing transformations cause subtle test
  failures when the source-of-truth toggle is enabled.
- Fake event consumers in tests must be context-aware: drop self-generated events in the
  owning service's tests, but process normally in other services' tests.
- Test fixture defaults must satisfy NOT NULL DB constraints.
