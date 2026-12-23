# BackendComponentTestRule extras

Rule choice, `withClassUnderTest`, seeding, and the H2-vs-MySQL decision all live in the parent
`SKILL.md`. This file holds only what that doesn't cover for monolith-owned-entity tests on
`BackendComponentTestRule`: the **events recipe**, a curated **examples** list, and a few
rule-specific **gotchas**.

For DB setup, follow `SKILL.md` §6: glob `**/*DbSeeder.kt` and reuse an existing seeder before
writing anything new (reuse → extend → local transaction helper for one-off setup → create when
the shape recurs). Don't maintain a seeder catalog here — it rots.

## Seeding

**Prefer production flows for entity updates.** Seeder parameters set creation-time state. When the
test protects a state transition, drive the update through production code; fabricating the
post-update state in a seeder can bypass the write path under test. When the update is incidental,
seeding the post-update state directly is fine. Prefer an existing state-transition fixture (e.g.
`TestBrandOrderStateTransitioner`) over installing a wide production updater graph.

Bad — seeder fabricates the state under test:

```kotlin
val brand = brandDbSeeder.seed(blockedForBrandStandards = true)
```

Good — seed initial state, then update through production:

```kotlin
val brand = brandDbSeeder.seed()
brandBlockingService.blockBrand(brand.token!!, BlockReason.BRAND_STANDARDS)
```

## Events (`TestEventBus`)

If the SUT publishes events (`EventPublisher.publish(...)`, hibernate `sync(event)`, or similar) or
consumes events from the bus, install `BackendDbInfraTestModule` and inject `TestEventBus`.
`BackendDbInfraTestModule` already installs `TestEventsModule()` and routes all
`EventPublisher.publish(...)` calls in production code (including hibernate `sync(event)` on entity
save) through `TestEventBus` instead of the real Kafka-backed bus.

**SUT publishes an event** — drive the SUT, assert on what landed on the bus:

```kotlin
@Test
fun `entity publishes event on create`() {
    val brandToken = Token.generate<BRAND>()
    transactor.callPrimary { session ->
        dbFooFactory.create(session, brandToken)
    }
    val event = eventBus.takeEvents<MyEvent>().single()
    assertThat(event.brandToken).isEqualTo(brandToken)
}
```

This is the right pattern for hibernate-listener-driven publication. Calling the entity's
`getEvent(...)` method directly with a mocked `WireAdapter` bypasses the listener and proves only
that the projection method returns the right fields — not that an event is actually published when
the row is saved. Use `TestEventBus` to verify the publication path end-to-end.

**SUT consumes events** — register the consumer with the bus via
`BatchEventConsumerModule.create<TheConsumer>()` (or `SingleEventConsumerModule.create<...>()` for a
non-batch consumer), then drive it by publishing events:

```kotlin
val rule: FaireTestRule = BackendComponentTestRule.Builder()
    .withEntities(DbFoo::class)
    .addModules(BackendDbInfraTestModule)
    .addModules(BatchEventConsumerModule.create<MyEventConsumer>())
    .build()

@Inject private lateinit var eventBus: TestEventBus
@Inject private lateinit var serviceEventFixture: ServiceEventFixture

@Test
fun `consumer enqueues job for product event`() {
    // Preferred: domain DSL via ServiceEventFixture — realistic ProductEvent shape.
    val product = serviceEventFixture.createProduct(brandToken = Token.generate())
    assertThat(jobPublisher.takePublishedJobs<DownstreamJob>().single().productToken)
        .isEqualTo(product.token)
}
```

Registering the consumer with `BatchEventConsumerModule.create<...>()` exercises the production
wiring that registers it with the bus — prefer it over calling `consumer.consumeBatch(...)`
directly, which silently passes if that registration is removed.

**`TestEventBus` vs `ServiceEventFixture`** (both available once `BackendDbInfraTestModule` is
installed): `TestEventBus` is for **validation** (`takeEvents<E>()`) and **low-level injection**
(`simulatePublish(event)` for an exact payload no DSL helper produces). `ServiceEventFixture` is for
**setup** — domain DSL helpers (`createProduct`, `createBrand`) that publish realistic events. You
often want both: `ServiceEventFixture` to seed inputs, `TestEventBus` to assert what the SUT
publishes. For working examples, see the `*BlockingServerTest` files under
`catalogs/src/componentTest/kotlin/com/faire/client/fake/`.

**Cross-service-owned data: emit the event, don't bind a Fake.** When another service owns the
write path (this service only holds a replica), prefer `ServiceEventFixture` + the real consumer
over a direct-write `*DbSeeder`, even if a seeder exists — see `SKILL.md` §6. Emit the owning
service's domain event and let the bound consumer populate the row so the test exercises the same
write path production uses. Register the consumer with
`BatchEventConsumerModule.create<TheConsumer>()` / `SingleEventConsumerModule.create<...>()` (or
a shared test module that installs it), and when the consumer lives in another module, add that
module to the test target's deps. Prefer existing domain DSL helpers on `ServiceEventFixture`
(e.g. `createProduct`, `seedBrandCustomer`); set fields explicitly when fixture defaults differ
from the state your test needs. Do not pull a heavy full-domain-graph builder into a lean
component test that only needs a token or FK. Never bind a `Fake*` of the owning service just to
skip replication.

Bad — local write / fake of data another service owns:

```kotlin
token = otherServiceDbSeeder.seed(...)
bind<CrmServiceClient>().toInstance(FakeCrmServiceClient(brandCustomers))
```

Good — install/register the real consumer, then publish via `ServiceEventFixture` domain DSL:

```kotlin
val customer = serviceEventFixture.seedBrandCustomer(brandToken, emailAddress = "buyer@example.com")
token = serviceEventFixture.createXxx(...).token
```

`seedBrandCustomer` is a `ServiceEventFixture` extension in `crm-client`'s `testFixtures` — the
pattern to copy when adding a domain DSL helper for another service's events.

## Reference examples (H2-default — copy these first)

Read whichever is closest to your test's shape, and **re-glob the path before copying** (file names
drift between source sets). All of these run on H2; none calls `.withMySql()` or a MySQL sidecar.

- `withClassUnderTest` only (handler, auto entities): `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/TaktileLimitIncreaseOutcomeHandlerComponentTest.kt`
- `withClassUnderTest` + no DB: `backend/backend-users/src/componentTest/kotlin/com/faire/users/sso/OktaSSOTokenValidatorTest.kt`
- `withClassUnderTest` + manual entities + inline mock, service driven in a write transaction: `backend/backend-shipments/src/componentTest/kotlin/com/faire/shipments/shipping_profile/RealBrandShippingOriginSyncServiceTest.kt`
- Service + brand seeding + cross-service row via `ServiceEventFixture`: `backend/backend-taxonomy/src/componentTest/kotlin/com/faire/taxonomy/ProductMetafieldsFetcherComponentTest.kt`
- Admin seeder wiring: `backend/backend-retailers/src/componentTest/kotlin/com/faire/users/AdminDbSeederComponentTest.kt`
- Service test + production-impl bind (skipping the heavy module): `backend/backend-pos/src/componentTest/kotlin/com/faire/backend/pos/RealPosDetectionServiceTest.kt`
- DynamoDB change-event consumer with faked external infra: `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/CreditsafeBusinessReportPullDynamoDBChangeEventConsumerComponentTest.kt`
- Service test that mocks a single external fetcher: `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/bm/BmTaktileLimitIncreaseEligibilityEvaluatorComponentTest.kt`
- Backfill / utility class: `backend/backend-financial-events/backend-financial-events-api/src/componentTest/kotlin/com/faire/financial_events/FinancialEventsBackfillUtilsTest.kt`
- Event consumer test: `backend/backend-direct/src/componentTest/kotlin/com/faire/direct/brand_relationship_activity/RecordBrandRelationshipActivityEventConsumerTest.kt`
- Factory test: `backend/backend-brand-promos/src/componentTest/kotlin/com/faire/promotional_events/PromotionalDiscountMatchingCapFactoryTest.kt`
- Single-table CRUD test: `backend/backend-help-center/src/componentTest/kotlin/com/faire/help_center/persistence/DbHelpCenterSupportAccessTest.kt`

MySQL-opt-in example (only if your SUT needs MySQL — see `SKILL.md` §3): `backend/backend-orders/src/componentTest/kotlin/com/faire/orders/brand_invoices/RealBrandInvoiceCalculatorComponentTest.kt`.

## Gotchas

- **`BackendDbInfraTestModule` is effectively mandatory.** `BackendComponentTestRule` installs
  `BackendComponentTestRelationalDBModule` regardless of `.withoutLifecycle()`, and its transitive
  bindings must be satisfied. Skip `BackendDbInfraTestModule` and you'll get 8+
  `MissingImplementation` errors at injector creation — even for tests that don't touch the DB.
- **Builder method order matters across types.** `.addModules(...)`, `withClassUnderTest`, and
  `withEntities` are on `BackendComponentTestRule.Builder`; `.withoutLifecycle()` and
  `.extraModules(...)` are on the parent `FaireTestRule.Builder` and return the base type. Call the
  subclass methods **before** the parent ones, or the next `.addModules(...)` won't compile.
- **Lifecycle defaults to ON** (Flyway needs it). `.withoutLifecycle()` only short-circuits
  `ServiceManager`/Flyway boot — it does **not** skip the DB module graph. Only use it when the test
  never touches the relational DB.
- **What the resolver auto-mocks.** Most of what `withClassUnderTest` cannot satisfy is bound to a
  strict auto-mock, and the injector still builds: an interface with no implementation in the
  graph (its module is not in the target's deps, or that target has no service-deps metadata), an
  interface with several implementations unless exactly one is named `Fake*`, `Noop*`, `Uncached*`
  or `InMemory*` (that one is bound), and qualified keys. The test log lists them
  (`[InjectableAutoResolver] auto-mocked: …`), and the test fails only when the SUT calls one
  (`no answer found for …`). When a collaborator the test exercises comes up mocked, add its module
  to the target's deps so the graph finds the implementation, or bind it in `addModules(...)`.
- **Service-deps metadata.** Every concrete class you pass to `withClassUnderTest(...)` or
  `withAdditionalDependencies(...)` needs service-deps KSP metadata; one from a target without the
  processor fails with `No pre-computed dependencies found for …`. Check `service_deps` in that
  class's BUILD before you choose this route. If it is off and turning it on would change a
  production BUILD, leave the class out, let Guice build it just in time, and list entities with
  `withEntities(...)`.
- **MySQL mode is set per class.** The rule flag and the Bazel macro are separate switches. A class
  in a `kt_jvm_backend_mysql_component_test_faire` target that omits `.withMySql()` still runs on
  H2: it pays for the MySQL sidecar without testing against it, and its injector fingerprint differs
  from the MySQL classes', so it can't share their injector. Every class in a MySQL target calls
  `.withMySql()`; classes that don't need MySQL go in an H2 target
  ([`maximize-injector-sharing/references/component-tests.md`](../../maximize-injector-sharing/references/component-tests.md),
  "Bazel changes").
