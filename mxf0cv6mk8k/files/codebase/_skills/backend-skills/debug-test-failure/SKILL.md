---
name: debug-test-failure
description: >
  Debug and fix local test failures in the Faire backend. Use when a test is failing locally
  and you need to understand why and fix it, the user says things like "this test is failing",
  "debug this test", "why does this test fail", "test passes alone but fails with others",
  "flaky test", pastes a test stack trace, or their tests break unexpectedly after code changes.
paths:
  - "**"
metadata:
  id: 31679ab9-fe70-4781-9955-c6b87e390e5c
  version: 4
  product_area: BACKEND_TEST_INFRA
---

# Debug Test Failure

This skill automates the diagnosis and fixing of local test failures. Rather than asking the user
to paste output or manually investigate, it runs the test, parses the results, reads the relevant
code, classifies the failure, and either fixes it or explains what's wrong with a concrete plan.

## Step 1: Identify the test

Figure out which test to debug from context. The user might provide:

- A fully qualified test class name
- A test method name
- A stack trace or error message
- A Bazel target or package path
- Just "the test I was working on" (check recent git changes for test files)

If unclear, check recently modified test files:

```bash
git diff --name-only HEAD | grep -E '(Test|Spec)\.kt$'
```

Determine the **module** and **test type** (test, integrationTest, componentTest) from
the file path. The source set is in the path: `src/test/`, `src/integrationTest/`, or `src/componentTest/`.

**Deriving the module and Bazel package from a file path:**
The file path tells you the module, the test type, and the Bazel package. For example:

- `backend/backend-address/src/integrationTest/kotlin/com/faire/address/FooTest.kt`
  → module: `backend/backend-address`, test type: `integrationTest`,
  package: `//backend/backend-address/src/integrationTest/kotlin/com/faire/address`
- `core/core-cache/src/test/kotlin/com/faire/cache/BarTest.kt`
  → module: `core/core-cache`, test type: `test`,
  package: `//core/core-cache/src/test/kotlin/com/faire/cache`

The module is everything before `src/`. The test target is in the nearest `BUILD.bazel` at or
above the test file; see `run-bazel` for target names.

## Step 2: Read the test code first

Before running anything, read the test file and the production code it tests. This gives you
context to interpret the failure correctly and avoids wasting a long test run.

1. Read the test class
2. Identify the production class(es) under test from the imports and method calls
3. Read those production classes
4. Check recent changes: `git diff HEAD -- <test-file> <production-files>` and
   `git log --oneline -5 <test-file>` to see if either was recently modified

This upfront reading is especially valuable because integration tests take 2-10 minutes to run.
Understanding the code first means you can often predict the failure category before waiting
for test output.

## Step 3: Run the test

Run the specific failing test to get a fresh failure:

Run `bazel test //<module>/path:test_target --test_filter='<fully.qualified.ClassName>' --config=remote_cache` (see `run-bazel`).

**If the test passes:**
This is a test-isolation issue. The test fails only when run alongside other tests. Progressively
widen the scope to find the interfering test:

1. Run the full test class: run `bazel test //<module>/path:test_target --test_filter='<ClassName>' --config=remote_cache` (see `run-bazel`).
2. If that passes too, run the whole module: run `bazel test //<module>/... --config=remote_cache` (see `run-bazel`).
3. Check for shared mutable state, cache leaks, or settings modified by other tests
   (see "Test Ordering / Isolation" in Step 5)
4. Ask the user how they were running the test when it failed — the scope matters

## Step 4: Parse the failure

After a test failure, read the failure from `bazel-testlogs/<path>/<target>/test.log` (see the
`run-bazel` skill) to get which test methods failed, the exception type and message, and the full
stack trace. A few things to know:

- The `:integration_tests` target runs every test in that directory, and `--test_filter` does not
  reliably narrow it to one method. To find one test's result, search test.log for the test name
  and the `✔` (passed) or `✘` (failed) shown next to it, and search for `<ClassName>.kt:<line>` to
  get the failing assertion's line number.
- That whole-suite run usually also includes failures from unrelated classes that only happen
  locally and pass in CI (a common one is "Test created ES indices, but did not query them"). So
  "the target failed locally" does not mean your test failed — confirm with that test's own ✔/✘.
- Only one `bazel` command can run per checkout at a time; a second `bazel test` started while one
  is still running waits for the first to finish, which can look like a hang.

## Step 5: Classify and diagnose

Using both the code you read in Step 2 and the failure output from Step 4, classify the failure
into one of these categories and follow the corresponding diagnosis path.

### Assertion Failure

The test ran but an assertion didn't match expectations.

**Diagnosis:**

1. Read the test method to understand what it's asserting
2. Read the production code being tested to understand the actual behavior
3. Determine: is the **test wrong** (expectations need updating) or is the **production code buggy**?
4. Check if the user recently changed the production code — if so, the test likely needs updating
   to match the new behavior. Use `git diff` on the files under test.
5. Check `git log --oneline -5 <test-file>` to see if the test was recently modified

**Common assertion pitfalls at Faire:**

- Comparing proto objects: use `.isEqualTo()` on individual fields, not the whole proto
- Token comparisons: make sure tokens are generated with `Token.generate<TYPE>()`, not hardcoded
- Translation strings: English strings should be hardcoded in tests; other locales use `StringTranslator.get()`
- Cache staleness: if the test mutates data then reads it back, caches may need invalidation.
  Use `TestCacheInvalidator.invalidateCacheWithUniquePrefix("CacheName")` — never `clock.advance`
  for cache invalidation

### Guice Binding / Injection Failure

Errors like `No implementation for X was bound`, `Could not find a suitable constructor`,
or `CreationException`.

**Diagnosis:**

1. Identify which dependency is missing from the error message
2. Check the test's `FaireBackendTestRule.Builder()` — does it include the right `.extraModules()`?
3. Search for the missing binding's module: `rg "bind(MissingClass" --type kt`
4. Check if a `@Provides` method exists for the missing type
5. Look for a Fake or test double in `src/testFixtures/` that should be bound

**Fix:** Add the missing module to `.extraModules()` in the test rule builder, or create a
test binding if one doesn't exist.

### H2 / MySQL Incompatibility

Tests that fail with SQL errors when running locally (H2 in-memory DB) but pass with MySQL.
Common symptoms:

- `JdbcSQLSyntaxErrorException` or `JdbcSQLDataException`
- SQL function not found (e.g., H2 doesn't support all MySQL functions)
- Collation or charset errors
- `ENUM` type issues (Faire uses VARCHAR for enums, not SQL ENUM)

**Diagnosis:**

1. Check if the test or code uses MySQL-specific SQL syntax
2. Look for raw SQL queries that use MySQL functions not supported by H2

**Fix:** Add `.withMySql()` to the test's `FaireBackendTestRule.Builder()`:

```kotlin
@get:Rule
val rule = FaireBackendTestRule.Builder()
    .withMySql()
    .extraModules(...)
    .build()
```

### NullPointerException / UninitializedPropertyAccess

**Diagnosis:**

1. Check the stack trace to find where the NPE occurs
2. If it's in test setup (`@Before`), a dependency likely wasn't injected — check `@Inject` annotations
3. If it's `lateinit property X has not been initialized`, the test rule may not be injecting the field.
   Ensure the field has `@Inject` (not `@javax.inject.Inject`) and the test rule is set up correctly
4. If it's in production code, trace the null value back to its source

**Common causes:**

- Missing `@Inject` annotation on a `lateinit var` field
- Using `@javax.inject.Inject` instead of `@Inject` (Jakarta/Google)
- Test rule not calling inject on the test class
- A Fake service returning null where the real service wouldn't

### Test Ordering / Isolation

The test passes when run alone but fails when run with other tests (or vice versa).

**Diagnosis:**

1. Run the test class in full: run `bazel test //<module>/path:test_target --test_filter='<ClassName>' --config=remote_cache` (see `run-bazel`).
2. If it passes alone but fails with the class, another test is leaking state
3. Check for:
   - Test-class fields (mocks, fakes, session containers, lambdas) bound with `.toInstance()`:
     the cached injector keeps the first test method's instances, so later methods' stubs never fire
   - Singleton fakes that are not `ResettableFake`, or whose `reset()` does not restore seeded state
   - Settings or fake configuration written before `testScenarioRunner.setup()`: replay restores
     the recorded state over it (see `test-scenario`)
   - Static, file-level, `by lazy`, or companion-object state (loggers, caches, metric instruments)
   - Database rows created by other tests (missing cleanup)
   - Cache entries from other tests (use `TestCacheInvalidator`)
4. If it fails intermittently even alone, check for thread-unsafe fakes called concurrently,
   fixed sleeps instead of bounded polls, and sorts with no unique tiebreak (see the
   "Flakiness gotchas" in `kotlin-testing`)
5. Confirm a fix with repeated uncached runs and the retry shim off:
   `--runs_per_test=5 --nocache_test_results --test_env=FAIRE_FORCE_MAX_ATTEMPTS=1`. Without the
   last flag, `bazel/test/kt_jvm_test_retry.sh` reruns failed methods in a fresh JVM, so a leak
   between methods passes every run.

**Fix:** Make stateful doubles `@Singleton @Inject` `ResettableFake`s bound with `.to<>()`, move
settings writes after `testScenarioRunner.setup()`, use `TestCacheInvalidator`, or ensure test data
isolation with unique tokens via `Token.generate<TYPE>()`. For a module-wide audit, use the
`injector-cache-reviewer` agent. Do not loosen an assertion to tolerate leaked state (`startsWith` →
`contains`); remove the leak, and where the output is shared or sorted, assert the exact set.

### Test-Only Setting Divergence (behavior your code trace can't explain)

Your reading of the code under test predicts one result, but the test produces another — rows
created, deleted, or modified that the code path you traced never touches. The usual cause is a
feature flag that is on only in tests, so the test runs a code path that production does not.

**Diagnosis:**

1. Once two or three careful re-reads of the code still predict a passing test, stop re-reading and
   get ground truth: add temporary logging that dumps the relevant state (e.g. every DB row for the
   entity and its flags) after each step of the test, run it once, and read what actually changed.
   One instrumented run beats hours of re-tracing.
2. Look for feature flags on the path under test declared with `defaultTestValue = true` and
   `defaultValue = false`. That combination means the test exercises a path production currently
   does not, so the test can behave unlike both production and your trace.
3. Remember that with `@RunJobs`, a job published inside a transaction runs as soon as that
   transaction commits. So a setup/creation helper (e.g. one that creates the entity under test)
   can run a background job — such as an initial data-population job — before the next line of your
   test, and that job can add or remove rows on its own.

**Fix:** Prefer to make the test pass with the setting on. A flag with `defaultTestValue = true` is
usually a feature mid-rollout that will become the production default, so the test should cover that
future behavior — adjust the scenario so it works correctly with the gated job running (e.g. order
the steps so the auto-published job produces the state you intend). Only when adapting would require
a large refactor — or the test deliberately targets today's production default — turn the flag off
in the test (`settingsMutator.writeSingleValue(flag, false)`) before the setup call that publishes
the job.

### Timeout / Slow Test

Tests failing with timeout exceptions or taking unusually long.

**Diagnosis:**

1. Check if the test is waiting on an async operation that never completes
2. Look for `@RunJobs` annotation — if missing, jobs won't execute and the test may hang
   waiting for side effects
3. Check for deadlocks in database operations
4. Integration tests are expected to take 2-10 minutes per class — if a single test method
   takes more than 60 seconds, something is likely wrong

### Compilation Error (Test Won't Even Run)

**Diagnosis:**

1. Run compilation first: run `bazel build //<module>/... --config=remote_cache` (see `run-bazel`).
2. Read the compilation error — usually a missing import, type mismatch, or API change
3. If a production API changed, update the test to match

## Step 6: Fix it

After diagnosing, apply the fix:

1. Edit the test or production code as appropriate
2. Re-run the specific failing test to verify the fix
3. If you changed production code, also run other tests in the same package to check for regressions: run `bazel test //<module>/... --config=remote_cache` (see `run-bazel`).
4. Run detekt on the module: run `bazel build //<module>/... --config=remote_cache` (a build step, not a test target — this also builds the Detekt lint targets under the module tree; see `run-bazel`).

If the fix isn't obvious or there are multiple plausible causes, explain your diagnosis to the
user and propose 2-3 possible fixes ranked by likelihood before making changes. The user knows
their code best and may have context that narrows down the root cause.

## Step 7: Explain what happened

After fixing, give the user a concise explanation:

- **Root cause**: what actually went wrong (one sentence)
- **Fix applied**: what you changed and why
- **Blast radius**: whether this might affect other tests or production behavior
- **Prevention**: if applicable, a one-liner on how to avoid this in the future (e.g.,
  "use `TestCacheInvalidator` instead of `clock.advance` for cache invalidation")

## Common Faire-specific patterns to watch for

These are recurring issues that surface frequently:

- **TestCacheInvalidator**: Always use `invalidateCacheWithUniquePrefix("CacheName")` instead of
  `clock.advance()` for cache invalidation in tests. Using clock advancement is brittle and can
  cause flaky behavior.

- **FakeTokenGenerator vs Token.generate**: Use `Token.generate<TYPE>()` for random tokens.
  Use injected `FakeTokenGenerator` for deterministic tokens in snapshot/scenario tests.
  Never hardcode string tokens like `"b_asdf".toToken<BRAND>()`.

- **H2 experiment**: CI runs some PRs with H2 instead of MySQL. If a test depends on MySQL
  behavior, add `.withMySql()` to the test rule builder. Don't use this as a blanket fix —
  only when the test genuinely needs MySQL-specific features.

- **Field injection in tests**: Test classes use `@Inject lateinit var` (field injection),
  not constructor injection. Production classes use constructor injection.

- **@RunJobs**: Integration tests that rely on async job execution need the `@RunJobs`
  annotation, otherwise jobs won't run and tests may fail waiting for side effects.
