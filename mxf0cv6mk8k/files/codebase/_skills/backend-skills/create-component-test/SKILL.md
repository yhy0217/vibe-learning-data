---
name: create-component-test
description: >
  Create a backend component test in the Faire monorepo. Use when writing a new component
  test, choosing the right test rule (BackendComponentTestRule, FairePersistenceTestRule,
  `@MiskTest`, or FaireTestRule), choosing the smallest Guice injector for a SUT, or
  deciding whether a SUT belongs in a component test vs an integration or unit test.
  Allowed SUTs - services, handlers, validators, factories, queries classes, fetchers,
  providers, single-table CRUD logic. Disallowed SUTs - `*Api` and `*Action` classes
  (those need integration tests). Trigger phrases - "create a component test",
  "write a component test", "componentTest", "test this service", "test this handler",
  "how do I test this class", "component vs integration test", "test without HTTP stack",
  "BackendComponentTestRule", "withClassUnderTest", "FairePersistenceTestRule",
  "@MiskTest startService false", "smallest test setup".
paths:
  - "**"
metadata:
  id: 48e274cb-cbb9-45c4-8a7c-9b7457cd7a37
  version: 17
  product_area: AI_TOOLS
---

# Create a backend component test

A component test exercises **one production class** — the system under test (SUT) — against
real collaborators wherever practical, with the **smallest Guice injector** that satisfies the
SUT's constructor graph. It lives in `src/componentTest/kotlin/`, mirrors the SUT's package, and
runs without the full backend service graph or HTTP/Action stack.

This skill is a top-to-bottom recipe. Work the steps in order: §1 gate → §2 name → §3 rule →
§4 copy a starter → §5 wire → §6 seed → §7 decompose if needed → §8 deps/Bazel/validate. It is
monorepo-wide (monolith, `*-persistence` modules, extracted Misk services). Converting an existing
integration test follows the same steps — name the SUT, then replace its tester-driven setup with
direct SUT calls and seeders (§1, §6).

> Example paths cited below were verified at authoring time but rot as files move between source
> sets. Re-glob any path before copying from it.

## 1. Gate: is this a component test?

**Allowed SUTs** — name exactly one of these:

- A single service class — `RealFooService`, `RealBarManager`, orchestrators.
- A single handler — job handlers, event/change-event consumers.
- A single validator, fetcher, provider, data-provider, or factory.
- A single `*Queries` object — **only** when it has composition logic (dynamic clause assembly,
  parameter-dependent ordering/projection, `@YawnProjection` mappings) **and** no calling service
  exercises that logic. Otherwise cover the query through a test on the calling service.
- Single-table CRUD logic.

**Disallowed → write an integration test instead.** The boundary is **what you are testing**, not
what the current test happens to use for setup:

- **`*Api` and `*Action` classes.** Testing the endpoint itself — request/response
  (de)serialization, Jersey/Misk filters, permission scopes, exception mapping — only runs in an
  integration test. If the behavior you care about _is_ that HTTP/Action layer, it stays an
  integration test.
- "The full brand-signup flow" or "whatever the integration test covered" — that is a call chain,
  not a SUT. If the SUT is a graph, decompose first (§7).

**UserTester is about setup, not the boundary — don't let it disqualify a conversion.** Most
integration tests being converted today drive setup through `userTester` / `brandUserTester` /
`*UserTester`. That does **not** mean the behavior can't be a component test. As long as the SUT
itself is not an `Api`/`Action`, the conversion move is to replace the tester with direct setup:
inject the SUT and seed its DB state with existing `*DbSeeder`s / `*ComponentTestFixture`s or a
local transaction helper (§6), then call the SUT directly. You only fall back to an integration
test when the thing under test genuinely needs the HTTP/Action/permission stack, not merely because
the old test used a tester to get its data in place.

> Removing `userTester` / `*UserTester` from setup is necessary but not sufficient. The underlying
> SUT can still be un-component-testable (e.g. a god-method) until you extract the behavior you
> care about into a smaller class (§5, §7). Don't assume swapping out the tester is always enough.

**Pure logic → write a unit test instead.** If the SUT has no DI, no DB, no clock, no I/O, it does
not need a component test. This is almost always true for **request/API validation** (required
fields, formats, ranges, cross-field invariants, enum branches) and **failure-path behavior**
("what does it return when the downstream throws?"). Extract the logic into an `internal object`
(use `refactor-extract-unit-tests`) and unit test every branch.

<!-- TODO: when the canonical "unit vs component vs integration" markdown doc lands, link it here
     and trim the inline layer-boundary guidance above to a one-line pointer. -->

## 2. Name the SUT

Every component test names **one** production class before you pick a rule — you can't size the
injector for a SUT you haven't fixed.

- **Test class name**: follow "Naming and structure" in
  [`references/component-test-conventions.md`](references/component-test-conventions.md). If a
  `<SutName>Test` already exists in another source set of the same package, disambiguate by
  behavior (`<SutName>BehaviorTest`, `<SutName>PersistenceTest`) — never two classes with the same
  FQN across source sets.
- **Package**: mirror the SUT's package.
- **Test method names**: describe behavior (`returns null when brand has no shipping origin`), not
  procedure (`setUp + run + assert`).
- **No class-level KDoc.** Conversion rationale and wiring narration belong in the PR description,
  not the test source. A one-line comment next to a genuinely surprising binding is fine.

If you can't name one production class, carve the SUT out first (`refactor-extract-unit-tests`) or
write an integration test.

## 3. Pick the rule

Choose by **where the SUT lives × whether it touches the DB**. The three DI rules are used about
equally across the codebase — there is no single default. `withClassUnderTest` is the common
mechanism on **all** of them.

| SUT location / shape                                                     | Rule                                               | Bazel macro                                          |
| ------------------------------------------------------------------------ | -------------------------------------------------- | ---------------------------------------------------- |
| Pure logic, no DI                                                        | _none — write a unit test (§1)_                    | n/a                                                  |
| DI, a few in-memory collaborators, no DB                                 | `FaireTestRule.Builder()` + tiny `KAbstractModule` | `kt_jvm_component_test_faire`                        |
| DB-backed entities owned by the **monolith**                             | `BackendComponentTestRule`                         | `kt_jvm_backend_h2_component_test_faire`             |
| DB-backed entities owned by a `*-persistence` module / extracted service | `FairePersistenceTestRule`                         | `kt_jvm_component_test_faire`, no MySQL sidecar (H2) |
| Misk service, real DI, no service lifecycle                              | `@MiskTest(startService = false)`                  | `kt_jvm_component_test_faire`, no MySQL sidecar (H2) |

### Default to H2 — for every component test, including `-persistence`

**H2 is the default database for all component tests. Use MySQL only when the SUT exercises a
MySQL-specific behavior** (the short list is in §8). This applies to **every** rule, including
`FairePersistenceTestRule` and `-persistence` modules — do not reach for MySQL just because the
SUT touches the DB or lives in a persistence module. H2 boots in seconds with no sidecar; MySQL
forces a sidecar on every run and is markedly slower.

How each rule selects H2 (the default) vs MySQL (opt-in):

| Rule                       | H2 (default)                                                         | MySQL (only with a §8 reason)                                                   |
| -------------------------- | -------------------------------------------------------------------- | ------------------------------------------------------------------------------- |
| `BackendComponentTestRule` | omit `.withMySql()`; `kt_jvm_backend_h2_component_test_faire`        | `.withMySql()`; `kt_jvm_backend_mysql_component_test_faire`                     |
| `FairePersistenceTestRule` | `.withoutMysqlModule()` + install `TestH2Module()`; no MySQL sidecar | default `TestMySqlModule` (drop `.withoutMysqlModule()`); add the MySQL sidecar |
| `@MiskTest` persistence    | install the H2 persistence module; no MySQL sidecar                  | install the MySQL persistence module; add the MySQL sidecar                     |

Every class in a `kt_jvm_backend_mysql_component_test_faire` target calls `.withMySql()`
([`references/backend-component-test-rule.md`](references/backend-component-test-rule.md#gotchas)).

`FairePersistenceTestRule` installs `TestMySqlModule` **by default**, so going H2 is an explicit
opt-out: call `.withoutMysqlModule()` and install `TestH2Module()` instead (drop
`BackendMySqlSchemaValidatorSuppressionsModule` — H2 binds no schema validators). Most
`-persistence` component tests today still default to MySQL; flipping them to H2 is the point of
this beta. If a specific `-persistence` SUT genuinely can't run on H2 (it trips one of the §8
MySQL-specific behaviors, or the module's H2 migrations aren't wired yet), that is a valid reason
to stay on MySQL — leave a one-line comment naming it.

### `withClassUnderTest(...)` — auto-wire the SUT's graph

`BackendComponentTestRule.Builder` exposes `withClassUnderTest(vararg classes: KClass<*>)` — it is
declared there and nowhere else, so the base `FaireTestRule.Builder` does not have it. Pass the SUT
and the
rule walks its `@Inject`-constructor closure (via the KSP-built `ServiceDependencyGraph`) and binds:
every concrete `@Inject` class in the closure; every interface with **exactly one** concrete impl in
the graph, or else its only impl named `Fake*`, `Noop*`, `Uncached*`, or `InMemory*` (none if two
match; see `InjectableAutoResolver.pickImpl`); and empty `MapBinder`/`Multibinder` shells for
**`Map`/`Set` params only**. **`List`
params are not auto-satisfied** — a `List<T>` dep becomes a strict auto-mock that fails on first
use; bind it manually (e.g. `bindList<PostRetailerSignUpHandler> {}`). The auto-resolved module is
the lowest-priority base (`Modules.override(auto).with(userModules)`), so anything you bind in
`addModules(...)` wins.

What it can't satisfy becomes a **strict auto-mock**, and every concrete class you pass it needs
service-deps KSP metadata ([`references/backend-component-test-rule.md`](references/backend-component-test-rule.md#gotchas)).

Cost: ~500ms cold per JVM (parsing the dependency-graph resources), <1ms warm; injector caching is
enabled by default and amortizes this cost across the whole class.

**Skip it** when the SUT depends on an interface with multiple impls (bind one explicitly), when the
test deliberately exercises a non-default impl, or when the closure is so small that manual binds are
clearer.

#### `mockTransitiveCollaborators = true` — last resort for a too-thick SUT

Pass `withClassUnderTest(SUT::class, mockTransitiveCollaborators = true)` to auto-mock the SUT's
entire transitive dep graph (strict `mockk()` per interface dep) instead of resolving real impls.
This is a **last resort** for a thick SUT whose resolved `Real*` cone would otherwise drag in
unresolvable inner-class deps. It is not a default and should not be used to avoid wiring work.

**Critical trap: the resolver stops at user-bound keys.** Installing any real module or explicit
`bind<X>()` for a collaborator marks that key as "user-bound" — the resolver stops walking at that
boundary and does **not** auto-mock the collaborator's own deps. You must satisfy its entire
dependency cone yourself. In practice this means you can't selectively go real on a single deep
collaborator — you either own its full cone or you let the auto-mock handle it. If satisfying that
cone requires a 600-line mega-module, that's a signal the SUT needs extraction (§7), not more
bindings.

## 4. Copy-paste starters

Each skeleton below is the **minimal canonical shape** for its rule — copy it to get a compiling
starting point, then adjust in §5–§6. The skeletons are deliberately tiny; for fuller real-world
patterns (seeding graphs, event assertions, vendor fakes) study the real tests listed under "Learn
from real tests" at the end of this section.

**BackendComponentTestRule** (monolith, DB-backed). `BackendDbInfraTestModule` is effectively
mandatory — without it you get 8+ `MissingImplementation` errors at injector creation, even for
no-DB tests.

```kotlin
@TagProductArea(ProductArea.SHIPPING)
internal class RealFooServiceTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        // Optional: bind only the off-SUT-path seams the test overrides (§5).
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                }
            },
        )
        .withClassUnderTest(RealFooService::class)
        .build()

    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var brandDbSeeder: BrandDbSeeder
    @Inject private lateinit var fooService: RealFooService

    @Test
    fun `returns origin for brand`() {
        val brand = brandDbSeeder.seed()
        assertThat(fooService.originFor(brand.token!!)).isNotNull()
    }
}
```

**FairePersistenceTestRule** (persistence module / extracted-service entities). List only the
entities the SUT touches.

Default to H2: `.withoutMysqlModule()` + `TestH2Module()` (the rule installs `TestMySqlModule`
otherwise — see §3 "Default to H2").

```kotlin
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class DbWebBridgeRunTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutMysqlModule() // default to H2; drop this only for a §8 MySQL-specific reason
        .extraModules(
            TestH2Module(),
            object : AbstractEntitiesModule() {
                override val entities: Set<KClass<out DbEntity>> = setOf(DbWebBridgeRun::class)
            },
            TestJobPublisherModule(),
            JobPublisherEntityListenerModule,
        )
        // .withoutSchemaValidation() // when installing a Faire fake-infra module (§6 faked infra)
        .build()

    @Inject private lateinit var transactor: Transactor
}
```

MySQL opt-in (only with a §8 reason): drop `.withoutMysqlModule()` and `TestH2Module()` (keep the
default `TestMySqlModule` + `BackendMySqlSchemaValidatorSuppressionsModule`), and add the MySQL
sidecar to the Bazel target.

**@MiskTest(startService = false)** (Misk service DI, no lifecycle).

```kotlin
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifyProductCaseSizeResolverTest {
    @MiskTestModule
    private val module = object : InstallOnceModule() {
        override fun configure() {
            install(FakeEnvModule())
            install(DefaultSettingsModule())
        }
    }

    @Inject private lateinit var resolver: ShopifyProductCaseSizeResolver
}
```

### Learn from real tests

The skeletons are the shape; real tests show the patterns. Find current, high-quality examples by
trait rather than memorized paths (file names drift between source sets), and **open the file to
confirm it still matches before copying**:

- **`BackendComponentTestRule` + `withClassUnderTest` + seeding** — glob
  `**/src/componentTest/**/*Test.kt` and grep for `withClassUnderTest`; `backend-net-terms`,
  `backend-shipments`, and `backend-product-listing-quality` have clean recent ones. For
  cross-service rows, seed via `ServiceEventFixture` (§6 / Events).
- **`FairePersistenceTestRule` entity/queries test** — look under a `*-persistence` module's
  `src/componentTest/` (e.g. `backend-web-bridge-persistence`, `orders-migrating-persistence`).
- **`@MiskTest(startService = false)` service test** — look under an extracted service's
  `src/componentTest/` (e.g. `shop-integration`, `crm`, `catalogs`).
- **Event publish/consume (`TestEventBus`, `ServiceEventFixture`)** — see the **Events** section in
  [`references/backend-component-test-rule.md`](references/backend-component-test-rule.md).
- **No-DB `FaireTestRule`** — grep `componentTest` for `FaireTestRule.Builder()` without a DB module
  (e.g. SSO token validators under `backend-users`).

When you find a good example, prefer one whose SUT and wiring resemble yours over the closest-named
file; the goal is to mirror a real, passing convention, not to match a name.

## 5. Wire the SUT

The binding ladder here and the seeding ladder in §6 are stated once in
[`references/component-test-conventions.md`](references/component-test-conventions.md), shared with
`component-test-conversion-review`. Below is the Faire-specific detail layered on those rules.

Let `withClassUnderTest(...)` resolve the closure. Add manual binds **only** for the seams the test
overrides, and put them in an **anonymous** `KAbstractModule` passed to `addModules(...)` — do not
create a `private object FooFakesModule : InstallOnceModule()` next to the test (see
[`references/pitfalls.md`](references/pitfalls.md) for why). Do not add a `bind<X>().to<Y>()` that
merely mirrors what the auto-resolver already binds.

**Default to real collaborators** — real DB, real validators, real `*Queries`, real lightweight
services. A component test that mocks every dependency exercises no integration; reviewers will send
it back. Reach for a mock only for:

- **External vendor clients** (Stripe, EasyPost, Avalara, Zendesk, Braze, Shopify). Prefer an
  in-module `FakeXxxServiceApi` (bound to the vendor's Retrofit/HTTP interface, reused across tests)
  when one exists; otherwise `mockk()`.
- **Out-of-process infra** (Kinesis, S3, Dynamo) — use a Faire fake module (`FakeAmazonDynamoDbModule`, etc.).
- **Non-determinism** — time (`TestClock`), randomness, UUIDs.
- **Side-effecting messaging** (`JobPublisher`, event publishers) when the SUT's contract is "I
  enqueued the right payload" — mock to capture and assert the payload.
- **A specific failure path** the test must drive (timeout, exception, empty result).
- **A real collaborator that drags in 4+ further deps the test never exercises** — mock it, or relax
  the impl's constructor visibility ([`references/cross-module-internal-wiring.md`](references/cross-module-internal-wiring.md)).

**Even at these seams, prefer an existing fixture over `mockk`.** Writing `every { ... }` stubs to
script a collaborator's return values is a signal the SUT depends on that behavior — bind the real
class (auto-resolved by `withClassUnderTest`) instead. Before writing any mock or new fake, search
for an existing fixture: grep for implementations of the interface (existing fixtures are named
`Fake*`, `Noop*`, `Stub*` or `Test*`, or are modules that bind the interface, and most live in a
`testFixtures/` source set). Reach for `mockk`
only to capture a side-effect payload, force a failure path, or — with `relaxed = true` — satisfy
a dependency graph genuinely too messy to wire.

```kotlin
// Bad — mock for a collaborator the SUT actually depends on.
bind<ConversionRateRetriever>().toInstance(mockk(relaxed = true))

// Good — the real impl (let withClassUnderTest resolve it) or an existing fixture.
bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
```

**When a new fixture is warranted** (a genuine external seam with no existing fixture), name it
`Fake<ServiceName>` — even if it starts as a no-op — and put it in the `testFixtures` source set
of the module that owns the production interface, not next to the first test that uses it, so
every test binds the same fixture. For an `X-api` interface, that is the implementation module
`X`. First use is not an exception. Name it `Fake*`, never `Stub*`, `Recording*`, or `NoOp*`, and
implement `ResettableFake` when it holds state.

```kotlin
// Bad: `private class FakeRetailerStoreTypeFetcher` at the bottom of the test file.
// Good: core/core-retailers/src/testFixtures/.../FakeRetailerStoreTypeFetcher.kt
@Singleton
class FakeRetailerStoreTypeFetcher @Inject constructor() :
    RetailerStoreTypeFetcher, ResettableFake { /* ... */ }
```

The smell rule below decides whether you need a new fake. This rule decides where it goes.

**Check auto-bind after you add a fake.** This matters only when the destination testFixtures
target sets `service_deps = True`. Then auto-bind (§3) can:

1. Swap silently: a test that auto-bound the real class now gets the fake. Run the component-test
   targets that depend on the testFixtures target and grep their `test.log` for
   `picked fake-named FakeX`.
2. Bind nothing: if the interface already had a fake-named impl, neither is bound and tests fail
   with `MissingImplementation`.

To fix either, bind the old impl explicitly in that test's `addModules(...)`.

**New bespoke fake = SUT smell.** Writing a _brand-new_ `Fake*` or `Noop*` for an in-house
domain collaborator (rather than reusing an existing one) is itself a signal the SUT is mis-sized —
stop and consider extraction (§7). Reusing an existing fake for a genuine external seam (vendor API,
XE rate service) is fine.

**Action-scoped deps.** If the SUT's method dereferences an `@CurrentUser ActionScoped<T>` on a
branch the test doesn't reach, the simplest fix is to seed inputs so that branch is never entered.
When you genuinely need to satisfy the scope, install an inline `ActionScopedProviderModule`:

```kotlin
install(object : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindConstant(
            typeLiteral<LocaleKey>(),
            LocaleKey.ENGLISH,
            annotatedBy = CurrentUser(),
        )
    }
})
```

**Dependency budget.** Most component tests target a SUT with **≤ 8 direct constructor deps**, at
most 1–2 of which bring deep cones. A SUT with 13+ deps where several are cone-shaped is signaling
the wrong test target — decompose it, don't pile on `mockk()` stubs.

**Plan the refactor before you touch the test.** During planning, look at the SUT's dependency
graph. If the SUT (or the specific method you're testing) hangs off a large, many-dependency class
— `RealAdminRetailerService` is the canonical example — the right move is usually to **extract the
functionality under test into a smaller, focused class first**, then component-test that. Pulling a
narrow collaborator out of a god-service means the test wires a handful of real collaborators
instead of mocking a dozen. Mocking your way around a huge constructor is the anti-pattern; the fix
is a refactor, not more `mockk()`s. **Do these extraction refactors as their own step, before
writing or converting the test** (use `refactor-extract-unit-tests`) — land the production refactor,
then add the component test against the smaller SUT.
Call this out in the plan so the refactor and the test change aren't tangled in one diff.

> If you bind a mock and the test doesn't use `@DisableInjectorCache` (caching is the default), read the **stale-mock trap** in
> [`references/pitfalls.md`](references/pitfalls.md) — class-field `mockk()`s silently stop firing.

## 6. Seed DB state

When the SUT needs rows, drive setup through shared fixtures — the top option that fits wins.

1. **Reuse an existing `*DbSeeder`** — glob `**/*DbSeeder.kt` (most live in
   `backend/backend-test/src/testFixtures/kotlin/` or the entity's `-persistence` `testFixtures/`).
   When another service owns the write path, use `ServiceEventFixture` with the real consumer.
2. **Extend a seeder with a default-valued parameter** when it hard-codes a field you must vary
   (e.g. add `active: Boolean = true` to `UserDbSeeder.seed()` and forward it through
   `RetailerSeed`). The default preserves every existing caller.
3. **Write a new `*DbSeeder`** for a backend entity that has none. `@Singleton`,
   `@Inject internal constructor(...)`, one `seed(...)` per shape (each opens its own transaction),
   default-valued params for every knob, returns the entity/token. Avoid heavy production factories
   (`RealDbBrandFactory`, `BrandBuilder`).

Writing persisted state from a `private fun` on the test class is not a step in this list. Treat it
as a last resort for a shape the old test built through a transaction that no seeder can express,
and say so when you use it. In particular, seeding through the canonical seeder and then re-reading
the row to set a persisted field that seeder should own is not one-off state — that field is a
missing default-valued parameter, so it belongs in option 2.

**Prefer production flows for entity updates.** Seeder parameters and local helpers set
**creation-time** state. When the test protects a state transition — or logic that depends on how
production performs it — drive the update through the representative production flow rather than
fabricating the post-update state in a seeder. Bad/good examples:
[`references/backend-component-test-rule.md`](references/backend-component-test-rule.md) → **Seeding**.

**Use the default clock time.** Do not set `TestClock` to a specific time unless the behavior
under test depends on it. When a converted test sets a specific time, check if the behavior needs
it. If not, remove it.

**Cross-service-owned data.** When another service owns the write path, seed via
`ServiceEventFixture` + the real consumer — not a local `*DbSeeder` — even if a seeder exists.
Details: [`references/backend-component-test-rule.md`](references/backend-component-test-rule.md) → **Events**.
Service-owned data still prefers existing `*DbSeeder`s.

**Existence-check rule.** Before referencing a seeder by name, verify it exists (glob
`**/*DbSeeder.kt`). Do not invent seeders — e.g. `RetailerUserDbSeeder` does not exist; the real ones
are `UserDbSeeder` (free-standing `DbUser`) and `RetailerDbSeeder` (retailer + owner user). Each
seeder opens its own transaction; compose by sequencing calls and passing tokens:
`val retailer = retailerDbSeeder.seed(); brandOrderDbSeeder.seed(retailer.token!!, brandToken)`.

**Entity side-effects.** Factory `create(...)` often writes side-effect rows (e.g.
`DbRetailerMarketingSetting`); declare them in `.withEntities(...)` — Bazel auto-discovery misses
them. **Faked infra.** S3/Dynamo/Kinesis paths: install the Faire fake module and
`.withoutSchemaValidation()` (or `BackendDbInfraTestModule` on `BackendComponentTestRule`).

## 7. Decompose orchestration

A test proving "A triggered B, and B produced the right result" is two-plus component tests, each
with its own SUT.

- **API shape** (`Api → validator → service → DB`): unit-test the extracted validator
  (`refactor-extract-unit-tests`); component-test the **service method** directly, not through the `Api`.
- **Job shape** (`orchestrator → publisher → handler → DB`): one publisher-side test (call the
  orchestrator, publisher is a mock/fake, assert the enqueued payload) and one handler-side test
  (call the handler directly with that payload — **no `@RunJobs`** — assert the DB write/return).
  The same split applies to event-bus and downstream-service flows.
- **Split one class into many.** If you're writing "a test for service + consumer + publisher," stop
  and write one component test per SUT.

**Mid-method reach litmus.** If reaching your assertions requires standing up collaborators that
execute _after_ the behavior you care about — because your target behavior is mid-way through a long
method that also triggers side effects (job publishes, downstream calls, related-record creation) —
the method is the wrong SUT. The side effects aren't incidental; they become prerequisites for
calling the method at all. **Extract the behavior you care about into a focused class and
component-test that instead.** This is distinct from the "graph-shaped SUT" smell above: the SUT
class may have few direct deps, but the single method is a god-function.

> **Example.** `RetailerSignupOrchestrator.completeRetailerSignup(...)` has 45 constructor deps and
> handles annual-figures persistence mid-method, followed by default-store creation, ~4 job
> publishes, and post-signup handlers. Wiring the real collaborators cascaded toward 20+ modules
> (retailer/conductor/orders/brands) because the `internal` service impls are only reachable via a
> 600+-line mega-module. The fix: extract `RetailerSignUpAnnualFiguresWriter @Inject constructor(
RetailerAnnualSalesUtils, IncomeRangesGenerator)` (2 deps) and delegate from the orchestrator.
> The component test wired all-real collaborators with zero bespoke fakes — only
> `FakeConversionRateRetriever` for the true external seam (XE rate service).

## 8. Wire deps, Bazel, validate

1. **Bazel** — wire the test into the module's `BUILD.bazel`. New files in an already-globbed dir
   are picked up automatically; a new dir needs its own `BUILD.bazel` (copy the macro a neighboring
   componentTest dir uses). If you moved a file out of `src/integrationTest/`, remove it from that
   target too. **Run the Bazel test and fix
   what it reports** — don't hand-tune the macro from memory. On a strict-deps miss, the Kotlin
   compile output prints a ready-to-run `buildozer 'add deps ...'` command for the exact target —
   apply it verbatim instead of hand-resolving labels one import at a time.

   **Import audit — do this before running.** Strict deps fails the build on imports that only resolve
   through a transitive dep. After writing the test, walk every import in the new file and confirm
   each source package maps to an explicit entry in the BUILD.bazel `deps`. Common misses: seeder
   classes (`UserDbSeeder`, `RetailerDbSeeder`) that live in
   the per-directory `backend_test_*` targets under `//backend/backend-test/src/testFixtures/kotlin/com/faire/...`
   (e.g. `//backend/backend-test/src/testFixtures/kotlin/com/faire/users:backend_test_identity_seeders`); entity classes (e.g.
   `DbRetailerMarketingSetting`) that live in a `*-persistence` module's Bazel target rather than
   the higher-level module target.

   **H2 is the default (§3); switch to MySQL only with a named reason.** On Bazel that means the H2
   macro / no MySQL sidecar by default, and the MySQL macro / sidecar only when the SUT trips a
   MySQL-specific behavior (`TINYINT(1)`, `utf8mb4_bin`, `JSON` path operators, `FULLTEXT`,
   `ON DUPLICATE KEY UPDATE`, gap locks, or migration replay that diverges from H2). Don't pick MySQL
   "to be safe"; leave a one-line comment naming the reason when you do.

2. **Validate:**

   - `./tools/hooks/pre-commit-or-push-hook.sh commit` (Detekt + trunk).
   - `bazel build //{module}/...` (see `run-bazel`).
   - `bazel test //{module}/src/componentTest/{package}:{target} --config=faire_remote_executor`
     (find `{target}` via `bazel query //{module}/src/componentTest/...`; Linux cloud agents; on
     macOS use `--config=remote_cache --local_test_jobs=1`)

   **Iteration economics:** batch the detekt + test targets into one invocation and run against
   `--config=remote_cache` while editing; reserve the full `--config=faire_remote_executor` run
   for **once per push-worthy state**, not per edit — a remote-executor round costs minutes even
   fully cached.

## 9. Pitfalls and cross-module wiring

Before merging, scan [`references/pitfalls.md`](references/pitfalls.md) for rule-agnostic traps
(stale `mockk()` when injector caching is enabled, `WireAdapter` recipe, mock-everything, named private
modules). For `BackendComponentTestRule` extras (the `TestEventBus` events recipe, copy-first
examples, and rule gotchas like builder ordering), see
[`references/backend-component-test-rule.md`](references/backend-component-test-rule.md). When a test
can't reference an `internal` impl across modules, see
[`references/cross-module-internal-wiring.md`](references/cross-module-internal-wiring.md) — do not
add a `Slim*BindingsModule`.
