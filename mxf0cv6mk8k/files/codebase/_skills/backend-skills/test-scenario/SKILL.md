---
name: test-scenario
description: >
  Apply the TestScenario framework (cache and replay DB setup in integration tests) after
  TestScenario is the right tool. Reuse an existing shared factory before adding a new Factory
  that repeats the same DB graph. Use for TestScenario/TestScenarioRunner questions, PR reviews
  of TestScenario usage, or speeding up an integration test class whose setup is shared DB
  entity creation. Do NOT use for converting integration tests to component or unit tests —
  use `create-component-test` or `refactor-extract-unit-tests` instead.
paths:
  - "**/src/integrationTest/**/*.kt"
  - "**/*TestScenario*.kt"
  - core/core-test-infrastructure/src/main/kotlin/com/faire/scenario/**
metadata:
  product_area: BACKEND_TEST_INFRA
  id: 1cdceb12-6580-4074-b580-ac8fd63add54
  version: 12
---

# TestScenario Framework

The TestScenario framework records database state during the first test method's setup
and replays it via fast SQL INSERTs for subsequent test methods, eliminating redundant
entity creation. A setup that creates brands, products, users, and orders might take
seconds — replaying the recorded INSERTs takes milliseconds.

## When to use TestScenario

TestScenario is a good fit when ALL of these are true:

1. **Integration test** — the class lives in `src/integrationTest/`
2. **Multiple test methods** share the same base setup (2+ methods benefit; 5+ is a clear win)
3. **Setup creates database entities** — brands, products, users, orders, settings, etc.
4. **Setup is not parameterized** — the class does not use `@RunWith(Parameterized::class)`

TestScenario is NOT appropriate when:

- The test class has only 1-2 test methods (caching overhead > benefit)
- Setup is purely in-memory (no DB writes to cache)
- Each test method needs fundamentally different base data

## How it works

```bash
First test method:     Factory.create() → record DB INSERTs + StatefulFake state → cache
Subsequent methods:    Truncate tables → replay recorded INSERTs → restore fakes → done
```

The `TestScenarioRunner` caches by `(Factory class, database type)`. On replay it truncates
the affected tables and re-inserts the recorded rows — no Factory code re-executes.
StatefulFake state (e.g., Redis) is deep-copied and restored as well.

## Implementation

### Step 1: Reuse an existing factory first (required)

A `TestScenario.Factory` is a **cached DB setup graph** (one cache entry per `Factory` class).
The default action is to **find a factory that already builds the same graph** (same entities
and compatible defaults), not to add `{TestClass}TestScenario` that repeats another factory’s
steps.

Do **not** reuse a factory whose graph is a **strict superset** (extra DB rows your test does
not need) unless those rows are provably harmless (no effect on queries, counts, eligibility,
or ordering). `setup()` replays the full recorded graph every time — tests cannot “trim” extra
rows by ignoring scenario fields.

Creating a duplicate factory:

- Splits caching across nearly identical graphs
- Adds review and maintenance cost
- Skips `composeWith`, which is the intended way to extend a shared graph

#### a. Define the setup graph your test needs

From the class’s shared `@Before`, list only **DB-backed setup**:

- Which **entity types** are created (users, brands, products, orders, settings rows, etc.)
- Which **relationships** matter (e.g. “retailer linked to brand order,” not just “a retailer exists”)
- What is **test-specific** vs **generic platform signup** (generic signup is usually already
  in a shared factory somewhere)

Ignore in-memory fakes, per-test settings overrides, and session actions (`logout()`, etc.) —
those stay in `@Before` after `setup()` (see [What goes WHERE](#what-goes-where)).

#### b. Search the module and upstream testFixtures

Search **before** writing a new `Factory`:

```bash
# Scenarios in the module under conversion (omit paths that don't exist)
rg "class \\w+TestScenario" \
  $(for d in <module>/src/testFixtures <module>/src/integrationTest; do [ -d "$d" ] && echo "$d"; done) \
  -g '*TestScenario*.kt'

# Who already calls setup on a shared factory (good patterns to copy)
rg "testScenarioRunner\\.setup\\(|composeWith\\(" <module>/src/integrationTest -g '*.kt'

# Cross-module baselines (adjust paths / Bazel testFixtures deps for your module)
rg "class \\w+TestScenario" backend/backend-test/src/testFixtures -g '*TestScenario*.kt' 2>/dev/null || true
```

Open candidates and read their `create()` (and scenario **fields**). Reuse when another factory
already produces the **same entities with compatible defaults**, even if field names differ.

Add a `testFixtures` dependency on the module that owns the shared factory when reusing across
projects (follow existing patterns in sibling tests in the same module). The scenario type and
nested `Factory` must be **`public`** in the provider module so consumers can inject them —
`internal` is fine for same-module reuse only (see Step 2 visibility rules).

#### c. Choose an outcome (generic rules)

| Situation                                                                            | Action                                                                                                                                                                                                        | Avoid                                                                                                                                       |
| ------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| Required graph **matches** an existing factory (same entities + compatible defaults) | `testScenarioRunner.setup(thatFactory)` in `@Before`; map scenario fields to test fields. **No new scenario class.**                                                                                          | New `{TestClass}TestScenario` that re-runs the same `create()` steps; reusing a **superset** factory when extra DB rows can change behavior |
| Required graph = **existing factory + small delta**, **one** test class              | `private` wrapper whose `create()` starts with `composeWith(existingFactory)` then only the **delta**                                                                                                         | Re-copying the entire baseline inside `create()`                                                                                            |
| Required graph = **existing factory + small delta**, **≥2** test classes             | One **`internal`** shared scenario (feature-named) in `test_scenarios/` or `testFixtures` whose `create()` `composeWith`s the base factory plus the delta; both classes call `setup()` on that shared factory | Two `private` wrappers with identical `composeWith(existingFactory)` + delta code                                                           |
| Same graph needed in **≥2** test classes, no factory fits                            | New **`internal`** shared scenario (feature-named), in `test_scenarios/` or `testFixtures`                                                                                                                    | Copy-paste the same `create()` into multiple `{TestClass}TestScenario` classes                                                              |
| Graph is **unique to one** class and not a subset of any existing factory            | `private class {TestClass}TestScenario` at file bottom                                                                                                                                                        | Promoting a one-off to shared prematurely                                                                                                   |
| Graph is **tiny** (minimal entities) and only **1–2** tests                          | Often skip TestScenario; keep inline `@Before`                                                                                                                                                                | Pulling a large shared factory that creates far more than the test needs                                                                    |

**Equivalence check:** If you can describe your `create()` as “factory X plus Y” without changing
X’s defaults, use `composeWith(X)` or `setup(X)` — do not fork X into a new class.

**When a new factory is justified:** defaults or side effects (country, commission, jobs, product
mix) that would **break other consumers** of an existing shared factory. Add a **narrowly named**
shared scenario for that variant (domain name, not the test class name), not a second generic
copy of the same actor set.

#### Illustrative shared factories (not exhaustive)

Repo-specific examples — always **search**; do not treat this list as complete:

- `backend/backend-test/src/testFixtures/kotlin/com/faire/test_scenario/`
- `<module>/src/testFixtures/**/test_scenario/`
- `<module>/src/integrationTest/**/test_scenarios/`

Examples agents often duplicate instead of reusing: multi-actor signup scenarios such as
`BrandAndRetailerAndAdminTestScenario`, `BrandAndAdminTestScenario`, `RetailerAndAdminTestScenario`
(under `backend-test` or `backend-brands` testFixtures). Grep finds the right one for your module.

#### Patterns (placeholders)

**Reuse only — no new scenario type:**

```kotlin
@Inject private lateinit var sharedBaselineFactory: SharedBaselineTestScenario.Factory
@Inject private lateinit var testScenarioRunner: TestScenarioRunner

@Before
fun setup() {
    val scenario = testScenarioRunner.setup(sharedBaselineFactory)
    // map only the fields this test class uses
}
```

**Extend via `composeWith`** — promote base fields to the top-level scenario (same shape as
[Composing scenarios](#composing-scenarios)); do not nest the composed scenario as a `base` field:

```kotlin
override fun create(): MyFeatureTestScenario {
    val base = composeWith(sharedBaselineFactory)
    val extraEntity = /* DB work not in base */
    return MyFeatureTestScenario(
        brandUser = base.brandUser,
        retailerUser = base.retailerUser,
        extraEntity = extraEntity,
    )
}
```

#### Stop: duplicate-factory red flags

- New `create()` **reimplements** another factory’s steps with no additional entities or meaningfully different defaults
- `{TestClass}TestScenario` **fields** are a subset of an existing shared scenario’s fields but `create()` rebuilds them anyway
- You cannot name what is **unique** about this graph vs an existing factory in one sentence

### Step 2: Naming and placement (only if Step 1 requires a new scenario)

Do not churn existing suites only to match naming unless you already touch that file.

#### Single-use (one test class)

| Rule            | Convention                                                                                                        |
| --------------- | ----------------------------------------------------------------------------------------------------------------- |
| **Location**    | `private class` at the **bottom of the same `.kt` file** as the test class — **not** nested inside the test class |
| **Name**        | `{TestClass}TestScenario` only when setup is **not** satisfied by an existing shared factory                      |
| **Visibility**  | `private` (file-scoped; only that test file can see it)                                                           |
| **File layout** | Test class first (`@Rule`, `@Inject`, `@Before`, `@Test` methods), then scenario + `Factory` at end of file       |

Do **not** use generic names (`TestScenario`, `Scenario`) — they collide with
`com.faire.scenario.TestScenario` in imports.

#### Shared (two or more test classes)

| Rule           | Convention                                                                                                           |
| -------------- | -------------------------------------------------------------------------------------------------------------------- |
| **Location**   | **Separate file** in `test_scenarios/` (same module) or `testFixtures` (cross-test reuse)                            |
| **Name**       | Describe **what setup provides** (e.g. `RestrictedAlcoholTestScenario`), not the first test class name               |
| **Visibility** | `internal` for same-module reuse; **`public`** scenario + `Factory` when exposed via `testFixtures` to other modules |

When a single-use scenario gains a second consumer, move it to its own file, rename to a
feature name, set `internal` (or `public` if the scenario lives in `testFixtures` consumed
across projects).

#### Scenario type shape

- Extend `TestScenario` (marker interface) via import — see Step 5; do not use fully qualified
  `com.faire.scenario.TestScenario` in source.
- Prefer a plain **`class`**, not `data class` — scenarios are not value objects.
- Nest `@Singleton class Factory` inside the scenario class.

### Step 3: Create the TestScenario class and Factory

**Single-use** — bottom of the test file (after the test class). Focus on `@Singleton` `Factory`,
plain `class` scenario type, and `create()` DB work — injectors and field mapping are in Step 4.

```kotlin
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

// --- end of MyApiTest.kt (test class with @Test methods is above) ---

private class MyApiTestScenario(
    val brandUser: BrandUserTester,
    val product: Product,
    val retailerUser: RetailerUserTester,
) : TestScenario {

    @Singleton
    class Factory @Inject private constructor(
        private val testFixtures: TestFixtures,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
    ) : TestScenarioFactory<MyApiTestScenario>() {

        override fun create(): MyApiTestScenario {
            val brand = testFixtures.createBrand()
            val brandUser = brandUserTesterFactory.create(brand.token!!)
            val product = testFixtures.createProduct(10, 10_00L, brand = brand)
            val retailerUser = retailerUserTesterFactory.create()

            return MyApiTestScenario(
                brandUser = brandUser,
                product = product,
                retailerUser = retailerUser,
            )
        }
    }
}
```

**Shared** — `test_scenarios/MyApiSharedSetupTestScenario.kt` (example path):

```kotlin
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class BrandAndRetailerTestScenario(
    val brandUser: BrandUserTester,
    val retailerUser: RetailerUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject private constructor(
        // ...
    ) : TestScenarioFactory<BrandAndRetailerTestScenario>() {
        override fun create(): BrandAndRetailerTestScenario { /* ... */ }
    }
}
```

Key conventions:

- Factory is `@Singleton`, uses `@Inject private constructor`, and extends `TestScenarioFactory<YourScenario>()`
- `create()` builds all shared entities and returns the populated scenario instance

### Step 4: Wire up the test class

```kotlin
internal class MyApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder().build()

    @Inject
    private lateinit var myApiTestScenarioFactory: MyApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var retailerUser: RetailerUserTester

    @Before
    fun setup() {
        val scenario = testScenarioRunner.setup(myApiTestScenarioFactory)
        brandUser = scenario.brandUser
        product = scenario.product
        retailerUser = scenario.retailerUser
    }

    @Test
    fun `example test`() { /* ... */ }
}

// MyApiTestScenario + Factory at bottom of file (see Step 3)
```

### Step 5: Imports

Use normal imports for framework types — **not** fully qualified names in scenario code:

```kotlin
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton
```

When using `NestingTestScenarioFactory`, add `import com.faire.scenario.NestingTestScenarioFactory`.

## What goes WHERE

This is the most important decision when converting a setup method. The rule of thumb:
**database entity creation goes in the Factory; everything else stays in `@Before`.**

### Move INTO the Factory's `create()` method

- Entity creation: `testFixtures.createBrand()`, `testFixtures.createProduct(...)`, `retailerUserTesterFactory.create()`
- Entity mutations that write to DB: `brandUser.addAddress(...)`, `brandUser.editBrand(...)`
- Settings writes via `settingsMutator.writeSingleValue(...)` — these write to the DB
  and are recorded/replayed. Move settings that ALL tests need into the Factory when
  every test reads them through DB-backed paths and replay is sufficient.
  Keep test-specific settings in the individual test methods.
- **Reviewers: do not flag a DB-backed `settingsMutator.writeSingleValue(...)` in `create()`
  as "lost on replay", "wiped between test methods", or "must be re-applied in `@Before`".**
  Under `FaireBackendTestRule`, `settingsMutator` is the DB-backed `CoreSettingsMutator`; the
  `settings` table is recorded and replayed for every test method, so the value persists. The
  only exception is a setting a test reads through an in-memory `DefaultSettingsMutator`
  overlay (see "Keep in `@Before`") — that overlay is not replayed; a plain `settingsMutator`
  factory write is.
- **User sign-up in the DB** (`retailerUserTesterFactory.signUp()`, etc.) — belongs in
  the factory. **Do not** put `logout()` only in `create()` for login tests (see
  [Login tests and session state](#login-tests-and-session-state)).

### Keep in `@Before` (AFTER `testScenarioRunner.setup()`)

- **`ResettableFake` configuration** — fakes that implement `ResettableFake` (not
  `StatefulFake`) are cleared before each test method and are **not** recorded on replay.
  Examples: `FakeRetailersServiceClient` (e.g. `seedInsiderBrandCoverage(...)`),
  `DefaultSettingsMutator` (in-memory settings overlay), many URL/session fakes. Call
  these in `@Before` after `setup()`, matching `InsiderCartLineItemsTest`,
  `InsiderEnrollmentOrderApiTest`.
- **In-memory fake configuration** — `FakeConversionRateRetriever.configureRate(...)`,
  `FakeSecretConfigVars.overrideSecret(...)`, etc. These aren't database-backed, so
  the TestScenarioRunner can't record/replay them.
- **DynamoDB/external fake table creation** — `FakeFaireDynamoDBClient.createTable(...)`.
  These are in-memory fakes, not the MySQL/CockroachDB that TestScenarioRunner records.
- **Test-specific configuration** that varies per test method.
- **EventBus clearing** — `eventBus.clear()` if needed.
- **`UserTester.logout()`** when tests must start logged out (login, MFA, rate-limit).
  See [Login tests and session state](#login-tests-and-session-state).
- **Security / login policy via `settingsMutator`** when every test method must see the
  same flags (MFA required, rate limits, etc.) — do not rely on factory-only writes if
  tests read through `DefaultSettingsMutator` after replay; set them here after `setup()`.

### Login tests and session state

Use when tests assert **login**, **MFA**, or **logged-out** starting state on a cached
`RetailerUserTester` / `BrandUserTester` / `AbstractUserTester`.

**Why `logout()` must not live only in `Factory.create()`:**

1. **`create()` runs once** when the scenario is recorded (first test in the class).
2. On **replay**, `RetailerUserTesterScenarioDataResetter` (and similar resetters)
   **log the user back in** with password `12345678` — not “stay logged out.”
3. `logout()` in `create()` only affects the **first** test; method 2+ start
   **authenticated** unless you `logout()` again in `@Before`.

**Factory:** cache **who exists in the DB** (`signUp()` / `create()`).

**`@Before` after `setup()`:** `logout()`, and security settings that must apply every method.

```kotlin
@Before
fun setup() {
    val scenario = testScenarioRunner.setup(myLoginTestScenarioFactory)
    retailerUser = scenario.retailerUser
    settingsMutator.writeSingleValue(SecuritySetting.ENABLE_LOGIN_ATTEMPTS_RATE_LIMITING, true)
    retailerUser.logout()
}
```

**Logged-in tests:** factory signup without `logout()` is fine — the resetter’s `login()`
is intended (most order/insider scenarios).

**Custom password:** replay reset uses `12345678`; use that in the factory or do not cache
the `UserTester` on the scenario.

**`@RunWith(Parameterized::class)`:** do not use TestScenario for the whole class; keep
per-test user setup.

### Order in `@Before` matters

```kotlin
@Before
fun setup() {
    // 1. In-memory fake config that the Factory's create() might depend on
    conversionRateRetriever.configureRate(BrandCurrency.DEFAULT, EUR, 1.0)

    // 2. Run the scenario — MUST happen before any direct DB writes
    val scenario = testScenarioRunner.setup(myApiTestScenarioFactory)
    brandUser = scenario.brandUser

    // 3. ResettableFake config, login/MFA settings, logout (when needed)
    settingsMutator.writeSingleValue(SecuritySetting.EXAMPLE, true)
    retailerUser.logout()

    // 4. Any other non-scenario setup
}
```

The TestScenarioRunner checks that no tables have been modified before it runs
(except infrastructure tables like `settings` and `user_sessions` — exempt from this
pre-setup check; note `settings` is still recorded and replayed). If you write
to DB tables before calling `setup()`, it throws an `IllegalStateException`.

## Running jobs during setup

If the Factory's `create()` needs background jobs to run (e.g., order processing,
translation jobs), annotate `create()` with `@RunJobs`:

```kotlin
@RunJobs
override fun create(): MyApiTestScenario {
    // Jobs enqueued here will be executed before create() returns
}
```

For opt-in job categories:

```kotlin
@RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
override fun create(): MyApiTestScenario { ... }
```

## Composing scenarios

When a scenario builds on another scenario's state, use `composeWith()`:

```kotlin
class Factory @Inject private constructor(
    private val baseScenarioFactory: BaseTestScenario.Factory,
) : TestScenarioFactory<MyScenario>() {
    override fun create(): MyScenario {
        val base = composeWith(baseScenarioFactory)
        // Build on top of base scenario's entities
        return MyScenario(base.brand, /* additional entities */)
    }
}
```

`composeWith()` runs the other factory's `create()` inline (no separate cache entry).
For independently cached inner scenarios, use `NestingTestScenarioFactory` instead.

## Checklist

Before considering the conversion done:

- [ ] No `@DisableInjectorCache` annotation (caching is the default; only add if this test has incompatible state)
- [ ] **Reuse first:** searched module + testFixtures for `*TestScenario`; read candidate `create()` methods; reused via `setup(sharedFactory)` or `composeWith` when the DB graph matches or is “existing + delta”
- [ ] No new `{TestClass}TestScenario` unless this class’s graph is not covered by an existing factory (can state what is unique in one sentence)
- [ ] Naming/placement (if new scenario needed): single-use → `{TestClass}TestScenario` at file bottom (`private`, not nested); shared → feature-named `internal` in `test_scenarios/` or `testFixtures`
- [ ] `ResettableFake` setup (retailer service, settings overlay, etc.) in `@Before` after `setup()`, not in the factory
- [ ] Login/MFA tests: `logout()` and per-method security settings in `@Before` after `setup()`, not only in `create()`; cached `UserTester` uses password `12345678`
- [ ] Imports: `TestScenario`, `TestScenarioFactory`, `TestScenarioRunner` (no `com.faire.scenario.*` FQNs in scenario declarations)
- [ ] `TestScenarioRunner` and `{Scenario}.Factory` injected (factory field name matches scenario, e.g. `myApiTestScenarioFactory`)
- [ ] Factory `create()` contains only DB entity creation (no in-memory fakes)
- [ ] `@Before` still configures in-memory fakes after `testScenarioRunner.setup()`
- [ ] All test methods still have access to the entities they need (via scenario fields)
- [ ] No defensive `ADAPTER.encode`/`decode` round-trips on Wire proto fields — Wire
      protos are immutable (all `val` fields, `immutableCopyOf` for repeated fields) and
      safe to share across replayed tests. Only deep-copy if you have a specific mutating
      caller in mind (rare).
- [ ] If a flake suggests state leakage between replays, suspect stateful collaborators
      (job publishers, event buses, in-memory caches) before suspecting the scenario's
      fixture objects
- [ ] Remove factory injections that moved into the TestScenario Factory (e.g.,
      `AdminUserTester.Factory`, `BrandUserTester.Factory`) from the test class
- [ ] Compilation passes: `bazel build //PROJECT/...`
- [ ] Tests pass: `bazel test //PROJECT/path:TARGET --test_filter='com.faire.*.YourTestClass'`
      (find `TARGET` via `bazel query //PROJECT/...`)
- [ ] Lint passes: `./tools/hooks/pre-commit-or-push-hook.sh commit`

## Common mistakes

See [references/common-mistakes.md](references/common-mistakes.md) for pitfalls (factory vs
`@Before`, login/logout, mutable state, duplicate factories) and how to fix them.
