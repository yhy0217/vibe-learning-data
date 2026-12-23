---
name: junit4-to-misk-test
description: >
  Convert `core/` projects' tests from JUnit 4 (`org.junit.Rule`, `org.junit.Test`,
  `@get:Rule FaireTestRule` / `FairePersistenceTestRule` / `ProductAreaTestSpanTagRule`,
  `@RunWith(Parameterized::class)`, `@Before`, `@After`, `@Ignore`) to misk-test (`@MiskTest` /
  `@MiskTestModule` with `FaireMiskTestModule` or `PersistenceMiskTestModule`, JUnit Jupiter), one
  PR per Linear issue (one project or a batch of up to 8 small projects), keeping every test case.
  Use when asked to "migrate core tests to misk-test", "convert JUnit 4 to @MiskTest", "remove
  FairePersistenceTestRule", "convert tests that use @Ignore / @After", "remove
  ProductAreaTestSpanTagRule", "move <project> off JUnit 4", or when picking the next project from
  the core misk-test migration list. Do not use for monolith (`backend/backend-*`) tests, for
  converting integration tests to component tests (use `create-component-test`), or for turning on
  injector reuse.
paths:
  - core/**/src/test/**/*.kt
  - core/**/src/componentTest/**/*.kt
metadata:
  id: 233b794a-ebe4-4a43-9b80-2f08d1ab1138
  version: 5
  product_area: BACKEND_TEST_INFRA
---

# JUnit 4 to misk-test (core projects)

Every rule here was proven in the pilot, `core/core-ratelimiter`
([PR](https://github.com/Faire/backend/pull/330503), Linear VALI-455), or in Linear VALI-933: 6
projects, 15 files, the JUnit 4 extras in step 3 and plain `FaireTestRule`, with the same case
count per class (VALI-933 has the counts). VALI-933 added `FaireMiskTestModule`
([PR](https://github.com/Faire/backend/pull/339308)). The pilot's
`src/componentTest/kotlin/com/faire/ratelimit/` package is the worked example: read
`DatabaseRateLimiterTest.kt` (simple case),
`PersistenceRateLimitTest.kt` (custom module) and `RealTeapotEndpointRateLimitingServiceTest.kt`
(parameterized tests) before you start.

Do not use `@Suppress`, do not add code comments, and do not delete, disable or weaken a test.
Keep the comments that are already in a test file.

One PR per Linear issue. A PR may hold a batch of small projects: up to 8 projects and about 15
JUnit 4 test files. Run every step below for each project in the batch.

## 1. Size the project and record a baseline

1. Count the JUnit 4 files: `git grep -lE '^import org\.junit\.([A-Z]|rules\.|runner)' -- '<project>/**/*.kt'`.
   If the count is far from what the task expects, or a batch goes over 8 projects or about 15
   files, stop and report.
2. List the rules in use: `grep -hE '@(get:)?Rule\b' -A3 <files>` (finds both `@get:Rule` and
   `@Rule @JvmField`). This skill covers `FaireTestRule` (no database),
   `FairePersistenceTestRule` (MySQL) and `ProductAreaTestSpanTagRule`. Stop and report any other
   rule (`FaireCockroachDbPersistenceTestRule`, `BackendComponentTestRule`, `TestName`,
   `TemporaryFolder`, custom `TestRule`s): they are not proven yet.
3. Proven JUnit 4 imports: `org.junit.Test`, `org.junit.Rule`, `org.junit.Before`,
   `org.junit.After`, `org.junit.Ignore`, `org.junit.runner.RunWith`,
   `org.junit.runners.Parameterized` and `org.junit.runners.Parameterized.Parameters`, with
   `@RunWith(Parameterized::class)` and plain `@Test`. Check for anything else:

   ```bash
   git grep -nE '^import org\.junit\.' -- <project> | grep -vE ':import org\.junit\.(jupiter|platform)\.' | grep -vE ':import org\.junit\.(Test|Rule|Before|After|Ignore|runner\.RunWith|runners\.Parameterized|runners\.Parameterized\.Parameters)$'
   ```

   ```bash
   git grep -nE '@Test\(|@RunWith\(|@Parameterized\.Parameter\b|@Parameter\b' -- <project> | grep -v '@RunWith(Parameterized::class)'
   ```

   ```bash
   git grep -n 'withoutLifecycle()' -- <project>
   ```

   If any of these prints anything (for example `@BeforeClass`, `Assume`, `Assert`,
   `org.junit.rules.*`, `@Test(timeout = ...)`, another runner, parameters injected into fields
   with `@Parameterized.Parameter`, or `FaireTestRule.Builder().withoutLifecycle()`), stop and
   report the files. This skill has no proven conversion for them.

   Then look for JUnit 4 base classes (`abstract` or `open`, often in `src/testFixtures`), in both
   directions: base classes in the batch whose subclasses are anywhere else in the repo, and batch
   tests that extend a JUnit 4 base class from another project. A base class and all its
   subclasses must move together, so if any of them is outside the batch, stop and report it.
   Example: `core/core-faire-direct`'s `CoreFaireDirectPromoCodeForOrderDataLoaderContractTest`
   has a subclass in `backend/backend-direct`.

4. Find the project's test targets:

   ```bash
   bazel query "tests(//<project>/...) except attr(name, '^_', //<project>/...)"
   ```

   Run them once before any change (see `run-bazel`; component tests use
   `--config=faire_remote_executor`). Save the case count per class from each target's
   `bazel-testlogs/<pkg>/<target>/test.xml`. You compare against this at the end. Before the
   change, the JUnit 4 classes' cases are in the `JUnit Vintage` suite. The `JUnit Jupiter` suite
   has `tests="0"` unless the target also holds classes that are already on JUnit Jupiter. To
   count cases per class and list names:

   ```bash
   grep -oE '<testcase name="[^"]*" classname="[^"]*"' <test.xml> | sed 's/()"/"/' | sort | uniq -c
   ```

   JUnit Jupiter adds `()` to each case name (`add comment` becomes `add comment()`). The `sed`
   removes it, so the output before and after can be compared with `diff`. This works only for
   classes without parameters. JUnit 4 and JUnit Jupiter name parameterized cases differently, so
   for a parameterized class compare only the number of cases.

   Also save the skipped count per class (`@Ignore` cases are skipped in the baseline). Some
   targets also hold classes that are already on JUnit Jupiter; leave them out of the comparison.

## 2. Build the test module

`@MiskTest` builds a fresh injector for each test method (unless the target sets
`misk_reuse_injector = True`; leave it off). It does not run anything `FaireTestRule` ran. Pick the
shared module by the old rule. Do not copy either module into the project.

- `FairePersistenceTestRule` → `com.faire.misk.persistence.PersistenceMiskTestModule`
  (`misk-core/src/testFixtures/kotlin/com/faire/misk/persistence/PersistenceMiskTestModule.kt`,
  Bazel target `//misk-core/src/testFixtures/kotlin:persistence_misk_test_module`).
- Plain `FaireTestRule` → `com.faire.misk.common.FaireMiskTestModule()`
  (`misk-core/src/testFixtures/kotlin/com/faire/misk/common/FaireMiskTestModule.kt`, Bazel target
  `//misk-core/src/testFixtures/kotlin:faire_misk_test_module`). `FaireTestRule` installs no
  database, so do not use `PersistenceMiskTestModule` here: its MySQL `Transactor` clashes with
  tests that bind `FakeMysqlModule` or their own `Transactor`. `FaireMiskTestModule()` installs
  `DefaultFaireTestModule(installGsonTypeAdaptersModule = true)`, like `FaireTestRule.Builder`.
  This binds `Gson`; misk requires `@Inject` constructors, so without it a test that needs `Gson`
  fails with `No injectable constructor for type Gson` (4 VALI-933 classes failed this way).
- `ProductAreaTestSpanTagRule` alone (a unit test with no injector) → no module and no
  `@MiskTest`. See step 3.

`PersistenceMiskTestModule` installs `FaireMiskTestModule(installGsonTypeAdaptersModule = false)`
and then the MySQL modules. Both modules give the first row and the last four rows of this table.
Only `PersistenceMiskTestModule` gives the MySQL row and the "other rule defaults" row:

| `FaireTestRule` behavior                                          | misk-test replacement                                                                                                                                                                                                                                                 | What failed without it in the pilot                                              |
| ----------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| default core modules                                              | `install(DefaultFaireTestModule())`                                                                                                                                                                                                                                   | Guice errors                                                                     |
| MySQL, Flyway, entity set, DB cleanup between tests               | `TestMySqlModule(installWriteModeModule = true)`, `InitializingServiceModule<TestMigratorService>()`, `PersistenceTestEntitiesModule()`, `ActionScopedSqlObservabilityModule()`, `QuerySniperModule(QueryTimeoutsConfig(Timeouts(null, null), Timeouts(null, null)))` | Guice errors; DB cleanup comes from `TestMySqlModule` → `TestHibernateModule`    |
| other rule defaults                                               | `EncryptionModule`, `FakeSlackModule()`, `TestAmazonS3Module`, `DefaultSettingsModule()`                                                                                                                                                                              | Guice errors                                                                     |
| clock reset to 2016-01-01 UTC                                     | `multibind<BeforeEachCallback>().to<ResetTestClock>()`                                                                                                                                                                                                                | `TestClock` is JVM-static; a later test saw an earlier test's time               |
| `Logger` appenders, `@WithLogLevel`, fail on unexpected ERROR log | `install(TestLoggingMonitorModule())`                                                                                                                                                                                                                                 | 18 cases failed: `Test*Appender` captured nothing                                |
| close `@ForTests` closeables after each test                      | `multibind<AfterEachCallback>().to<ForTestsAutoCloser>()`, bound before `TestLoggingMonitorModule`                                                                                                                                                                    | silent: un-indexed query checks never run, metrics never cleared, executors leak |
| reset `ResettableFake`s, Caffeine, `RecordedMetrics`              | `install(ResettableFakeModule)` and `bindSet<TestSetupTeardownHook> { to<ResettableFakeResetHook>() }`                                                                                                                                                                | silent: stale metrics can make `assertThatMetric(...).isNotNull()` pass          |

Do not use:

- `BaseFaireMiskTestModule` (misk-core): it installs `TestRateLimiterModule`, a web server and
  settings, which can replace the code under test.
- `ReusedInjectorResetModule` (misk-core): its hook skips the first test of each injector, so with
  fresh injectors it never resets.
- Anything from `core-test-infrastructure-junit4` (for example the internal
  `RequiredFaireTestModule` or `DeadlineProviderResetHook`). If a test sets a request deadline,
  stop and report: the deadline reset is not ported yet. A test sets a deadline when it calls
  `DeadlineProvider.set`, `setAtLeast`, `setFromRequest` or `setFromTimeoutHeaderValue`, or when it
  sends a request through a web server: `DeadlineFilter` and `DeadlineInterceptor` set a deadline
  on every web request, with or without `@Deadline`. Calling an action class directly does not set
  one. To check, run the command below and read each file it prints:

  ```bash
  git grep -nE 'DeadlineProvider|DeadlineWrapper|ActionScopedDeadlineModule|WebServerTestingModule|MiskTestingServiceModule|OkHttpClient' -- '<project>/src/**'
  ```

If a project needs a binding that the shared module does not have, add it to the project's own
module. Change the shared module only when every user needs the change, because all migrated
projects install it.

Keep the project's own fake or feature modules unchanged. Each test combines them with the
harness, so feature modules stay free of runner setup:

```kotlin
@MiskTest(startService = true)
@TagProductArea(ProductArea.BOT_DEFENSE)
internal class DatabaseRateLimiterTest {
    @MiskTestModule
    private val module = Modules.combine(
        PersistenceMiskTestModule,
        TestCoreRateLimiterModule(supportDatabaseRateLimiter = true),
    )
```

A test that passed its own module to `.extraModules(object : KAbstractModule() { ... })`
installs `PersistenceMiskTestModule` as the first line of that module instead.

A test that passed existing modules, `.extraModules(A, B, C())`, lists them after
`PersistenceMiskTestModule`: `Modules.combine(PersistenceMiskTestModule, A, B, C())`. The same goes
for `FaireMiskTestModule()`.

A test that also called `.addOverrideModules(X)` wraps the combined module, the same way
`FaireTestRule.Builder.toModule()` does:

```kotlin
@MiskTestModule
private val module = Modules.override(
    Modules.combine(FaireMiskTestModule(), A, B),
).with(X)
```

## 3. Convert each test file

- `@get:Rule val rule = ...Builder()...build()` (or the same rule declared with `@Rule @JvmField`)
  → the `@MiskTestModule` field above.
- Add `@MiskTest(startService = true)` on the class. The old rule started the `ServiceManager`
  (it runs migrations), so keep `startService = true`.
- `org.junit.Test` → `org.junit.jupiter.api.Test`; `org.junit.Before` / `@Before` →
  `org.junit.jupiter.api.BeforeEach` / `@BeforeEach`. Keep `@Inject lateinit var` fields.
- `@After` → `@AfterEach` (`org.junit.jupiter.api.AfterEach`). JUnit Jupiter runs `@AfterEach`
  methods before `AfterEachCallback` extensions, so the method still runs while the misk injector
  and the `@Inject` fields are live, as it did inside the old rule. Keep the method even if a fresh
  injector makes it look unneeded.
- `@Ignore("reason")` → `@Disabled("reason")` (`org.junit.jupiter.api.Disabled`), same reason
  text. The cases are still reported as skipped, and no injector is built for them, as before.
- `@get:Rule val tagRule = ProductAreaTestSpanTagRule()` → delete the field, its import and its
  Bazel dep. Every Bazel test macro (`kt_jvm_test_faire`, `kt_jvm_unit_test_faire`,
  `kt_jvm_component_test_faire`, sharded and auto-expanded tests) adds the JUnit 5
  `ProductAreaTestSpanTagExtension` as a runtime dep and sets
  `-Djunit.jupiter.extensions.autodetection.enabled=true`, so every JUnit Jupiter test is tagged
  from `@TagProductArea` with no code. A class whose only rule was this one becomes a plain JUnit
  Jupiter test: no `@MiskTest`, no module.
- Remove `@DisableInjectorCache`: it is a `FaireTestRule` setting and does nothing under misk.
- Keep the comments that are already in the file. Do not add new ones.
- `@WithLogLevel` keeps working through `TestLoggingMonitorModule` (both shared modules install
  it).
- `@RunWith(Parameterized::class)` → `@ParameterizedTest` plus a source on every test method.
  Remove the constructor parameter; each test method takes it as a parameter instead, and
  private helpers that read it get it as an argument:
  - Existing `@Parameterized.Parameters @JvmStatic fun xs()` in the companion: drop
    `@Parameterized.Parameters`, keep `@JvmStatic`, and add `@MethodSource("xs")` to each method.
  - A fixed list of booleans, strings or numbers: `@ValueSource(...)` on each method, and delete
    the companion.
  - `@Parameterized.Parameters(name = "...")` (or imported as `@Parameters`) →
    `@ParameterizedTest(name = "...")` with the same pattern on each method. A `{n}` in the pattern
    is filled only from parameters the method declares; on a method that declares fewer, drop
    `name = ...` and keep the default name, which includes the case index (`MoneyTest` in
    `core-money`).
  - JUnit Jupiter passes the source's arguments by position and ignores extra ones at the end. A
    method may declare only the first parameters it uses (`fun multiply(currency: CurrencyUnit)`
    for `arrayOf(currency, symbol)`). A method that uses none of them stays
    `@ParameterizedTest` with no parameters, so the case count does not change. Never declare a
    parameter the method does not use: detekt `UnusedParameter` fails, and `@Suppress` is not
    allowed.
  - Many constructor parameters, or class fields computed from them (`MoneyFormatterTest`,
    `NoMinorUnitMoneyFormatterTest` in `core-money`): add a nested `internal data class` that
    holds one case, with the computed fields as properties and a `toString()` that prints the old
    name pattern. `@MethodSource` returns a list of it, each method takes it as its only parameter
    and wraps its body in `with(case) { ... }`. Use `@ParameterizedTest(name = "{0}")`. Wrap lines
    that the extra indent pushes past 140.
  - Do not use JUnit 6 `@ParameterizedClass`. It passes locally, but in CI the Datadog CI
    Visibility agent's JUnit 5 listener throws a `NullPointerException`
    (`TracingListener.testMethodExecutionStarted`) on every case, so all of them error.
- Import order: other packages first, then `java.*`, `javax.*`, `kotlin.*`. Max line length is 140.

When done, both of these must print nothing:

```bash
git grep -n 'import org\.junit\.' -- <project> | grep -vE 'import org\.junit\.(jupiter|platform)\.'
```

```bash
git grep -nE '@(get:)?Rule\b|@RunWith|FaireTestRule|FairePersistenceTestRule|ProductAreaTestSpanTagRule' -- <project>
```

## 4. BUILD.bazel

Do not touch Gradle files.

- Test target: remove `@maven//:junit_junit` and
  `//core/core-test-infrastructure/core-test-infrastructure-junit4/src/testFixtures/kotlin:core_test_infrastructure_junit4`;
  add `@maven//:com_squareup_misk_misk_testing`, and `@maven//:org_junit_jupiter_junit_jupiter_params`
  if you used `@ParameterizedTest`.
- If you removed `ProductAreaTestSpanTagRule`, also remove
  `//core/core-test-infrastructure/core-test-infrastructure-datadog-product-area-tagger/core-test-infrastructure-datadog-product-area-tagger-junit4/src/testFixtures/kotlin:datadog_product_area_test_tagger_junit4`.
  A plain JUnit Jupiter unit test needs `@maven//:org_junit_jupiter_junit_jupiter_api` (or
  `_params`) and no misk deps.
- If you removed `@DisableInjectorCache` and nothing else in the target uses `com.faire.test.*`,
  also remove
  `//core/core-test-infrastructure/core-test-infrastructure-api/src/main/kotlin:core_test_infrastructure_api`.
- Every target whose sources import `PersistenceMiskTestModule`: add
  `//misk-core/src/testFixtures/kotlin:persistence_misk_test_module`; for `FaireMiskTestModule`,
  add `//misk-core/src/testFixtures/kotlin:faire_misk_test_module`. Both are separate from
  `//misk-core/src/testFixtures/kotlin:misk_core`, so do not expect `misk_core` to provide them.
  Add `@maven//:com_google_inject_guice` if the target uses `Modules` and lacks it.
- Then run `bazel run //bazel:unused_deps --config=remote_cache -- //<pkg>/...` and apply the
  printed `buildozer` commands. Repeat until it prints none. The tool also prints many
  `no Target-Label ... kotlin-stdlib.jar` lines. They are not errors. Only lines that start with
  `buildozer` matter (`grep '^buildozer'`).

## 5. Validate

1. Run the project's test targets with `--config=faire_remote_executor`.
2. Read each `test.xml`, not only the Bazel summary. `kt_jvm_test_flaky` retries failed tests,
   so a target can say `PASSED` with `failures="1"` in the XML. Require:
   - each converted class has its baseline `JUnit Vintage` count in the `JUnit Jupiter` suite
     (use the command in step 1.4). A class without parameters also keeps the same case names.
     Compare per class, not suite totals: a target can also hold classes that were already on
     JUnit Jupiter;
   - the `JUnit Vintage` suite has `tests="0"` (no converted class has cases left there);
   - `failures="0"`, `errors="0"`, and the skipped count per class equals the baseline (0 unless
     the class had `@Ignore`).
3. Build the detekt targets, including the `manual` type-resolution ones. Leave out the
   `detekt_create_baseline*` targets:

   ```bash
   bazel build $(bazel query "kind(detekt, //<project>/...) except attr(name, 'create_baseline', //<project>/...)") --config=remote_cache
   ```

4. A local pass is not enough. CI adds the Datadog CI Visibility agent, which local runs do not
   have. Wait for `buildkite/dev-backend-core` on the PR, and read the failing cases in the job's
   `test.xml` artifact if it fails. To check the counts in CI, group the Datadog CI Visibility test
   events for the PR's commit by `@test.suite` and `@test.framework`: each converted class must
   show its baseline count as `junit5`. If the task does not allow a PR
   (for example, a push-only dry run), report that CI was not run. Do not say the migration is
   validated.

## 6. PR

Follow `pr-description-backend`. In the description, list every problem that is new for each
project in the batch and how you fixed it. If a fix is not in this skill, add it here in a
follow-up PR once CI is green.

## Known differences

- misk starts services before running the bound `BeforeEachCallback`s; `FaireTestRule` ran its
  hooks first. No pilot test depended on this. Data seeded at startup could be cleared by
  `ResettableFakeResetHook`; check this first if a converted test cannot see startup data.
- The old rule's manual resets (config overrides, fake Redis, Caffeine, deadline) are not ported.
  This is safe only because each test gets a fresh injector. Do not turn on
  `misk_reuse_injector` as part of a migration PR.
