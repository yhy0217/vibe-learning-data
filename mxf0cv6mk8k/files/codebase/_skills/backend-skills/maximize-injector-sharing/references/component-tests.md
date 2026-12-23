# Component tests (`BackendComponentTestRule`)

`SKILL.md` describes the `FaireBackendTestRule` integration-test case, where a cohort converges by
unioning Guice **modules** alone. `BackendComponentTestRule` needs more than that, and the Bazel work
is usually smaller. This file holds only the deltas; everything in `SKILL.md` that isn't contradicted
here still applies — one Bazel package per invocation, no widened suppressions, benchmark the whole
target in seconds.

Read this file when the folder under conversion is a `src/componentTest/` package whose classes build
`BackendComponentTestRule.Builder()`. A package that mixes both rules is two cohorts: a
`@ShareInjectorByModule` name is scoped to one package, but the two rule types can never produce
equal fingerprints, so give each rule its own `moduleName`.

## Why unioning `modules` alone converges almost nothing

`BackendComponentTestRule.Builder.injectorFingerprint()` folds in four inputs the integration rule
doesn't have: `entityRoots`, `classUnderTestSet`, `boundDependencySet`, and
`mockTransitiveCollaborators`. A component-test cohort's members test _different_ classes by
construction, so `withClassUnderTest(...)` alone keeps every fingerprint distinct even after the
module lists match. Measured before #288631: only 9 of 52 candidate cohorts converged on modules
alone.

`@ShareInjectorByModule` therefore carries four more arguments, and the KSP-generated object
additionally implements `SharedTestFixture` with the unioned sets. The builder consumes it through
`withSharedFixture(...)`, which installs the object as an override module _and_ reads the unioned
entity roots / classes under test / additional dependencies / auto-mock flag at fingerprint and
`build()` time.

## The shape of a converted class

Before:

```kotlin
internal class ProductMetafieldsFetcherComponentTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(TestBackendProductEventConsumerModule)
        .withClassUnderTest(ProductMetafieldsFetcher::class)
        .build()
```

After:

```kotlin
@ShareInjectorByModule(
    moduleName = "TaxonomyTestFixture",
    modules = [BackendDbInfraTestModule::class, TestBackendProductEventConsumerModule::class],
    classesUnderTest = [ProductMetafieldsFetcher::class],
)
internal class ProductMetafieldsFetcherComponentTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withSharedFixture(TaxonomyTestFixture)
        .build()
```

Every fingerprint-affecting call moves into the annotation and the builder chain collapses to a
single `withSharedFixture(...)`. As with the integration case, each class declares **only its own**
needs — the KSP processor unions across the cohort. Name the cohort `<Package>TestFixture`
(`TaxonomyTestFixture`, `BrandOrderPayoutRulesTestFixture`), not `*SharedTestModule`: for component
tests the generated object is a fixture, not just a module.

`withSharedFixture` already calls `addOverrideModules(...)` for you. Do not also install the
generated object yourself, and do not reach for `addOverrideModules(TaxonomyTestFixture)` in place of
`withSharedFixture` — that installs the modules but skips the entity/class-under-test union, so the
fingerprints stay divergent and nothing shares.

## What moves into the annotation

| Builder call                                                          | Fingerprint field             | Annotation argument                     |
| --------------------------------------------------------------------- | ----------------------------- | --------------------------------------- |
| `.addModules(NamedObject)`                                            | `addedModules`                | `modules = [NamedObject::class]`        |
| `.withEntities(DbFoo::class)`                                         | `entityRoots`                 | `entities = [DbFoo::class]`             |
| `.withClassUnderTest(Foo::class)`                                     | `classUnderTestSet`           | `classesUnderTest = [Foo::class]`       |
| `.withAdditionalDependencies(Bar::class)`                             | `boundDependencySet`          | `additionalDependencies = [Bar::class]` |
| `.withClassUnderTest(Foo::class, mockTransitiveCollaborators = true)` | `mockTransitiveCollaborators` | `mockTransitiveCollaborators = true`    |

Two compile-time checks fire from the KSP processor, both naming the offending class:

- every `entities` entry must be a `com.faire.persistence.DbEntity` subtype;
- `mockTransitiveCollaborators` is a flag, not a set, so it cannot be unioned — **every** cohort
  member must pass the same value. A thick SUT that needs `true` belongs in its own cohort unless the
  whole package can adopt it.

`entities`, `classesUnderTest`, and `additionalDependencies` are only unioned into `KClass` literals,
never instantiated, so the `modules` eligibility rules (named `object` or zero-arg-constructor class)
don't apply to them.

## What can't move, and what to do about it

Builder flags aren't expressible in the annotation. A class that keeps one still compiles and still
passes — it just gets its own injector, and `TestInjectorFactory` logs a drift warning naming both
classes. Component-test flags that diverge a cohort: `withMySql()`, `withoutLifecycle()`,
`withoutSchemaValidation()`, `withCustomTransactors(...)`, `withRedisBackedDataProviders(...)`.

Worse than diverging: a module the fingerprint can't trust makes `injectorFingerprint()` return
**null**, and that class shares with nobody at all. `StatelessModuleValidator.isProvablyStateless`
rejects anonymous modules (`object : KAbstractModule() { ... }`), factory-built instances
(`BatchEventConsumerModule.create<T>()`, `Modules.override(A).with(B)`), and any named class carrying
instance fields. This is the most common blocker in a component-test package by a wide margin — 248
of the blocked classes across 127 surveyed packages are blocked by an inline anonymous module alone —
and the fix is promotion, not exclusion. `SKILL.md` → **Hoisting anonymous and factory-built
modules** has the survey breakdown, the `rg` command that finds all three shapes, a real before/after
pair from the `com.faire.retailers` conversion, and the two cases where hoisting is wrong.

Promote to a named `object` in its own file (same package), then name it in `modules`:

```kotlin
internal object TestBrandOrderMoneyChangerModule : KAbstractModule() {
    override fun configure() {
        bind<BrandOrderMoneyChanger.CurrencyConversionRateDataLoader>()
            .toInstance(NoOpBrandOrderCurrencyConversionRateDataLoader)
    }
}
```

The same wrapper works for a factory call or a `Modules.override(...)` chain — put the
`install(...)`/`bind(...)` inside `configure()` and the outer `object` is provably stateless.
`TestBackendProductEventConsumerModule`
(`backend/backend-products/src/testFixtures/kotlin/com/faire/product/`) is the pattern to copy for
event-consumer registration. Promote only where the same instantiation serves every class that needs
it; two classes needing different constructor arguments are two configurations, so give each its own
object (and, if they must both be in the builder, accept two cohorts).

Real examples of each blocker live in
`backend/backend-risk/src/componentTest/kotlin/com/faire/risk/brand_order_payout_rules/`:
`BrandVolumeSpikeRuleTest` and `BrandOrderEditRuleTest` (anonymous module),
`BrandInstrumentRecentlyChangedRuleTest` (`Modules.override(...)`), and
`BrandLevelRetailerPaymentInfoRuleTest` (an anonymous module _and_ `withRedisBackedDataProviders`,
which no annotation argument can carry). All four were left out of the pilot cohort rather than worked
around.

## Bazel changes

Add `share_injector_modules = True` to the target that compiles the package, and add
`//core/core-test-infrastructure/core-test-infrastructure-api/src/main/kotlin:core_test_infrastructure_api`
to its `deps` (that's where the annotation lives). Both component macros —
`kt_jvm_backend_h2_component_test_faire` and `kt_jvm_backend_mysql_component_test_faire` — forward it
through `kt_jvm_component_test_faire`.

Component packages are usually already `auto_expand = False`, i.e. one JVM for the whole package, so
`SKILL.md`'s Step 5 concentration work is already done and `share_injector_modules` only adds the KSP
plugin. Confirm that before doing any sharding work. If the target _is_ `auto_expand = True`, the flag
also puts the package's full `*Test.kt` set on every shard (compiled once into a shared
`_<name>_shared_srcs` library) so the generated union is identical regardless of which shard a class
lands in; shard targets still select only their own classes at runtime.

The split that usually does matter is **H2 vs MySQL**. A single `withMySql()` class both diverges the
cohort and, if it sits in a `kt_jvm_backend_mysql_component_test_faire` target, makes every other test
in the package pay for the MySQL sidecar. Carve those classes into their own target and leave the
cohort on `kt_jvm_backend_h2_component_test_faire`, as the risk pilot does:

```python
kt_jvm_backend_h2_component_test_faire(
    name = "backend_risk_component_test",
    auto_expand = False,
    exclude = _MYSQL_TESTS,
    package = "com.faire.risk.brand_order_payout_rules",
    share_injector_modules = True,
    ...
)

kt_jvm_backend_mysql_component_test_faire(
    name = "brand_order_payout_rules_mysql_component_test",
    srcs = _MYSQL_TESTS,
    auto_expand = False,
    package = "com.faire.risk.brand_order_payout_rules",
    ...
)
```

One canonical list in two roles, per `SKILL.md` Step 5. After splitting, re-run the Step 0 coverage
audit — `--select-package` on the carve-out target selects by package, not by `srcs`, so verify with
`bazel query 'labels(srcs, //<pkg>:<target>)'` that no class now runs in both targets, and add
`select_classes_from_srcs = True` if it does.

Timeouts: component targets default to `size = "medium"`, `timeout = "moderate"` (300s in Bazel), so
`SKILL.md`'s 240s aim doubles as headroom against the macro's own timeout, not just CI variance.

## Entity unions and the `@Inject` field-scan gap

The cohort's H2 schema is the union of every member's entity roots plus everything
`EntityAutoDiscoverer` finds from the unioned `classesUnderTest`. That is the point — one injector
instead of N — but it means adding one class with a large entity cone raises the build cost of the
single shared injector for everyone. If a cohort's injector build gets slower than the sum of the
builds it replaced, that class belongs outside the cohort. Measure; don't assume either way.

One real failure mode: `BackendComponentTestRule` also scans the test class's own `@Inject` fields for
entity roots, and that scan runs _after_ the fingerprint is computed. When a class builds the
injector first, its field-scanned entities are in the schema; when it reuses a cohort injector built
by another class, they aren't, and Guice fails loudly at `injectMembers` time with a missing binding
(or the query fails on a missing table). Fix it by declaring what the helper needs explicitly —
`entities = [DbFoo::class]` in that class's annotation, which unions it into the cohort for everyone —
never by pulling the class out of the cohort as a first move.

## Auto-mocks

`withClassUnderTest` + `mockTransitiveCollaborators = true` auto-mocks collaborators at the SUT
boundary, and those mocks are bound once at injector-creation time. Since a cohort injector now
crosses class boundaries, #288631 registers every auto-mock into an `@AutoMockedByResolver`
multibinding and clears their stubs both between methods (`BackendComponentTestRule.setUp`) and on
each cohort class transition (`FaireTestRule`'s `onGroupClassChange`). No test-side action is needed
for those.

What is still on you: a `mockk()` held in a test-class field and bound through a module is _not_ an
auto-resolver mock and is not cleared by that path — see `create-component-test`'s
`references/pitfalls.md`. If a converted class stubs shared state in `@Before` and asserts on it
later, verify the cohort run, not just the single-class run.

## Verifying it actually shared

Per `SKILL.md`, an annotation that compiles is not a result. Check all three:

1. KSP log line at build time: `ShareInjectorByModuleProcessor generated <pkg>.<Name> from N
modules, N entities, N classesUnderTest across N test classes` — confirms the cohort's membership
   and that the entity/CUT union is non-empty.
2. `test.log`: count the builds. `grep -c "Built injector in" test.log` is the reliable signal, and
   for a single-target package fully converged into one cohort it must be **1**. Classes
   deliberately outside the cohort each add one — `product_listing_quality` keeps a plain
   `FaireTestRule` class that builds its own `fingerprint=declined` injector before and after — so
   count the cohort's builds, not the file's total, when the package isn't uniform.

   **Do not grep for `Reusing cached Guice injector for <Class>` alone — it is a false positive.**
   An unconverted package emits that line constantly, because `TestInjectorFactory` reuses its
   cached injector for every test method after the first _within_ a class, not just across classes.
   The key on the line says which cache answered: `key=class:<FQN>` is per-class caching and can
   only ever be intra-class, so it proves nothing, while `key=fp:<fingerprint>` is the cross-class
   cache. `key=fp:` is necessary but not sufficient — a class that already opts into sharing hits
   its own `fp:` entry on its second method and logs it too — so read it by checking that one `fp:`
   key appears under two different `<Class>` names, and let the build count above decide. Both
   `backend-persistence` conversions land on 6 `key=fp:` reuses over one build. The fingerprint
   cache holds 5 entries per JVM process, so keep a target to one fingerprint (three is the
   practical maximum).

3. No `@ShareInjectorByModule(moduleName = "...") is not actually sharing an injector` warning. When
   it fires, it names both classes and the likely cause; the fix is either moving the divergent input
   into the annotation or splitting the cohort — never weakening an assertion.

Then benchmark the whole target before and after with `--nocache_test_results`, and report critical
path and total compute in seconds, exactly as `SKILL.md` Step 4 requires.

Four measured conversions, each a single target with `auto_expand = False` (so critical path equals
total compute), run with `--config=faire_remote_executor --nocache_test_results`:

| Package                                            | Before | After | Injector builds | Tests |
| -------------------------------------------------- | ------ | ----- | --------------- | ----- |
| `backend-queues/.../pull_based_assignment`         | 39.6s  | 20.1s | 4 → 1           | 35    |
| `backend-brand-safety/.../product_listing_quality` | 9.7s   | 8.1s  | 5 → 1           | 58    |
| `backend-persistence/.../com/faire/retailer`       | 20.0s  | 15.3s | 5 → 1           | 7     |
| `backend-persistence/.../com/faire/brand`          | 32.1s  | 19.5s | 4 → 1           | 7     |

The win tracks the number of builds removed, not the test count — and not the milliseconds in the
`Built injector in` lines, which cover Guice graph construction only. `pull_based_assignment` shed 3
builds whose logged Guice time totalled 0.6s and gained 19.5s of wall clock, because each avoided
build also skips an H2 schema creation, a lifecycle start, and a Hikari pool setup. The counterpoint
is `product_listing_quality`: most tests of the four, least gained (1.6s), because the whole target
only ran 9.7s to begin with. Read the "before" build count and the target's total, not the test
count, when deciding whether a package is worth converting.

## Reference examples

- `backend/backend-taxonomy/src/componentTest/kotlin/com/faire/taxonomy/` — three classes, zero
  divergence, `share_injector_modules = True` on an existing H2 `auto_expand = False` target. The
  simplest complete conversion; read this one first.
- `backend/backend-risk/src/componentTest/kotlin/com/faire/risk/brand_order_payout_rules/` — cohort
  plus a MySQL carve-out target, plus four classes deliberately left out for the blockers above.
- `backend/backend-persistence/src/componentTest/kotlin/com/faire/retailer/` and
  `.../com/faire/brand/` (#291625) — packages that already carried `@ShareInjectorByFingerprint` and
  shared nothing, migrated to `@ShareInjectorByModule`. Read these for the no-op case.
- `backend/backend-queues/src/componentTest/kotlin/com/faire/queues/pull_based_assignment/` and
  `backend/backend-brand-safety/src/componentTest/kotlin/com/faire/brand/quality/product_listing_quality/`
  (#291622) — the two smallest complete conversions: annotation plus BUILD change, no hoisting.
- Framework side, when behavior is unclear: `ShareInjectorByModule.kt` and `SharedTestFixture.kt`
  (`core/core-test-infrastructure/core-test-infrastructure-api/`),
  `BackendComponentTestRule.Builder.withSharedFixture` / `preResolutionFingerprint`, and
  `BackendComponentTestRuleFingerprintTest` (which fails if a new binding-affecting builder field is
  added without being fingerprinted).
