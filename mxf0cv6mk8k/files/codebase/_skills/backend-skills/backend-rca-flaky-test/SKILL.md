---
name: backend-rca-flaky-test
description: >
  RCA specialist for backend flaky test tickets. Investigates non-deterministic test failures
  by pulling historical failure data from Datadog CI Visibility, classifying error patterns as
  infrastructure noise vs real flakiness, and tracing test-specific failures to their root cause
  in code. Detects false-positive tickets where the failure is unrelated to the test itself.
disable-model-invocation: true
metadata:
  id: 8671a8a6-932f-4c7f-9e26-8ad9c169736a
  version: 3
  product_area: QUALITY_TOOLING
---

# Backend Flaky Test RCA Specialist

Specialized investigation skill for backend flaky test tickets. Follows the **rca-protocol**
for self-selection.

## Prerequisites

Before running this skill, locate the **rca-protocol** skill which defines the self-selection
logic:

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
1. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
1. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

## Relevance Criteria

This specialist is relevant when the ticket matches **any** of these signals:

**Keywords** (in title):

- "Backend Flaky Test"

**Keywords** (in title or description):

- "flaky test"
- "flaky"
- "non-deterministic"
- "intermittent test failure"

**JIRA labels**: `flaky-test`

If none of these signals match, return the skip response per rca-protocol.

## Investigation Playbook

Run these phases in order. Be specific and data-driven at every step.

### Phase 1: Ticket Analysis

1. Fetch the JIRA ticket with `jira:fetch_jira_issue` (includeComments: true, includePullRequests: true)
2. Extract the test name from the ticket title. Auto-generated tickets follow the pattern:
   `"Backend Flaky Test: <test method name>"` — strip the prefix to get the method name.
3. **Clean the test name**: strip trailing `()` if present. Jira titles sometimes include
   parentheses (e.g., `ReadConversationV3Action()`) but Datadog stores the name without them
   (e.g., `ReadConversationV3Action`). Failing to strip these will cause zero results in Phase 3.
4. Extract any additional context:
   - Error messages or stack traces in the description or comments
   - Trunk links (the description typically contains a Trunk Test Detail page URL)
   - Transition time / when the flake was first detected
5. Record the cleaned test method name for Phase 2.

### Phase 2: Test Code Discovery

Locate the test class in the backend codebase so we know the fully qualified class name (needed for
Datadog) and can later read the test code.

1. Search the backend codebase for the exact test method name:
   - Use `github-remote:search_github_code` or grep the local repo for the test method name string
   - The test file will be under `src/integrationTest/`, `src/test/`, or `src/componentTest/`
2. From the file path, derive:
   - **Gradle module name**: the top-level directory in the file path. This is the Datadog test
     service prefix — it is NOT always `backend`.
     Examples:
     - `backend/backend-brands/src/...` → module = `backend`
     - `messenger/src/...` → module = `messenger`
     - `payments/src/...` → module = `payments`
   - **Fully qualified class name** (suite): convert the path after `kotlin/` to dot-separated
     package + class name.
     Example: `messenger/src/integrationTest/kotlin/com/faire/messenger/MessengerActionsV3Test.kt`
     → suite: `com.faire.messenger.MessengerActionsV3Test`
   - **Full Datadog test name**: `<module>.<suite>.<method name>`
     Examples:
     - `backend.com.faire.brand.BrandCatalogLocaleApiTest.admin user can update and get locale for another brand`
     - `messenger.com.faire.messenger.MessengerActionsV3Test.admin user cannot call ReadConversationV3Action`
3. Read the test file to understand:
   - What the test does (the test body logic)
   - How the test is structured (JUnit 4 vs JUnit 5, `@MiskTest`, test rule setup)
   - What modules/fakes are installed
   - Whether there are `@BeforeEach`/`@AfterEach` or `@Before`/`@After` hooks

### Phase 3: Datadog CI Visibility — Historical Failure Analysis

Query Datadog CI Visibility for the full history of this test's failures. This is the key data
source for understanding whether the flakiness is real or infrastructure noise.

1. Use `datadog:get_datadog_tests_by_name` to fetch **failed runs**:

   - `test_name`: the full Datadog test name from Phase 2 (e.g., `backend.com.faire.brand.BrandCatalogLocaleApiTest.admin user can update and get locale for another brand`)
   - `status`: `"fail"`
   - `from`: `"now-30d"` (or wider if the ticket references older failures)
   - `limit`: 50

   **CRITICAL**: This tool's `test_name` parameter must be the full Datadog name including the
   module prefix and the fully qualified class name. Short names will return zero results.
   The module prefix comes from the Gradle module directory (Phase 2), NOT always `backend.`.

   If the query returns zero results, verify:

   - The module prefix is correct (e.g., `messenger.` not `backend.` for messenger tests)
   - The method name doesn't contain trailing `()` that Datadog strips
   - Try `datadog:get_datadog_tests_by_commit` with `is_e2e: false` and a known commit SHA
     as a fallback to discover the correct `full_name` format

2. Also fetch **passing runs** to get the total run volume (needed for false-positive classification):

   - Use the same `datadog:get_datadog_tests_by_name` with `status`: `"pass"` and `limit`: 1.
   - The `total_results` field in the response gives the total number of passing runs in the
     time window. Combined with the fail count, this gives the failure rate.

3. Collect all distinct error messages from the failed results. Group failures by error message pattern.
4. Count total failures, total passes, and how many failures fall into each error category.

### Phase 4: Failure Classification & False Positive Detection

Classify each error category from Phase 3 as **infrastructure noise** or **test-specific**.

**Known infrastructure errors** (not caused by the test itself):

| Pattern                                                                  | Category                                                                                                                                         |
| ------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `EntityManagerFactory is closed`                                         | DB shutdown race — background task (e.g., `FetchTableSizeTask`) tries to access DB after `EntityManagerFactory` is torn down during test cleanup |
| `Unable to create injector` / Guice `BindingAlreadySet`                  | Guice module wiring conflict — happens when module dependencies change across the monorepo and the test's injector can't be built                |
| `Unable to create injector` / Guice `MissingImplementation`              | Missing Guice binding — same category as above, dependency wiring issue                                                                          |
| `DuplicateMappingException` (Hibernate column mapping)                   | Schema/entity mapping conflict — a column is mapped by two different logical names                                                               |
| `TestMigratorService [FAILED]` / `Expected to be healthy after starting` | Service startup failure — test infrastructure failed to boot the service graph                                                                   |
| `PSQLException: Connection to 127.0.0.1:26257 refused`                   | CockroachDB unavailable — DB out of memory or not running in the Buildkite agent                                                                 |

**Ambiguous errors** (require investigation to classify):

| Pattern                                 | Notes                                                                                                                                                            |
| --------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Unexpected ERROR messages were logged` | Could be cross-test contamination from a background job, or a real error from this test's code path. Always proceed to Phase 5 to trace the error to its source. |

**Test-specific errors** (likely caused by the test or code under test):

| Pattern                                                                       | Category                                             |
| ----------------------------------------------------------------------------- | ---------------------------------------------------- |
| `AssertionError` with assertion on test output (e.g., `expected X but got Y`) | Logic or ordering bug in the test or production code |
| `NullPointerException` / `IllegalArgumentException` in production code paths  | Code bug triggered by specific test data or timing   |
| `TimeoutException` / test hangs                                               | Async operation not completing, possible deadlock    |
| Errors from classes that ARE directly exercised by this test                  | Real bug or flaky behavior in the code under test    |

**Decision logic:**

- If **ALL** historical failures are infrastructure errors AND the failure rate is below **1%**
  (use the fail count and pass count from Phase 3), this is a **false positive**. The test itself
  is not flaky — it was collateral damage from infrastructure instability.
  → Skip to Phase 6 with the false positive conclusion.

- If **ALL** failures are infrastructure errors but the failure rate is **1% or higher**, proceed
  to Phase 5 to investigate the underlying cause. High-frequency infrastructure errors indicate a
  persistent problem worth understanding, not just dismissing.

- If **ANY** failures are test-specific, proceed to Phase 5 for deeper investigation.

- If the errors are mixed (some infrastructure, some test-specific), focus Phase 5 on the
  test-specific errors — they are the real signal.

### Phase 5: Root Cause Analysis

Investigate the actual cause of the flakiness. The goal is to find the root cause, not just
classify the error. Follow these steps regardless of the error type.

**1. Trace the error to its source.**

- Extract the key error message or exception from the Datadog failures.
- Search the codebase for where this error is produced — the `throw`, `logger.error`, or
  assertion that generates it. Read that code to understand what conditions trigger it.

**2. Read the production code.**

- Follow the code path from the error back to understand the behavior. If an assertion fails,
  read the production code being tested to understand when it could produce a different result.
- If the error comes from infrastructure (e.g., a background job, a framework callback), read
  that infrastructure code to understand its lifecycle.

**3. Examine the test lifecycle and cleanup.**

- Read the `beforeEach`/`afterEach` hooks, test rules, and framework callbacks to understand
  what state is set up and torn down between tests.
- Look for gaps: is something not being reset? Is there shared mutable state (Kotlin `object`
  singletons, static fields) that persists across tests? Is there a race between background
  threads and test teardown?
- Don't assume the test infrastructure works correctly — read the actual code.

**4. Identify the non-determinism.**

- What makes this test pass sometimes and fail other times? Common sources:
  - Ordering assumptions on unordered results (collections, DB queries without `ORDER BY`)
  - Async operations not fully drained before assertions
  - Time-sensitive logic that behaves differently under CI load
  - Test data collisions when tests run in parallel
  - Shared state leaking between tests or from background threads
  - Fakes that behave non-deterministically

**5. Never recommend suppression or workarounds.**

- The fix should address the root cause, whether it's in the test code, the production code,
  or the test infrastructure.

### Phase 6: Synthesis

Correlate findings across all phases and reach one of two conclusions:

**False positive** (infrastructure noise, very low frequency): the test itself is not flaky —
its failures are collateral damage from infrastructure instability. Describe the specific
infrastructure error and why it's unrelated to the test, citing the failure/total-run counts and
which error category every failure falls into. No fix is needed for the test; the infrastructure
error should be tracked separately if it recurs at high frequency — if more than 10 flaky test
tickets trace to the same infrastructure issue, bump that infrastructure ticket's priority.

**Real flakiness**: describe the concrete root cause (ordering issue, shared state, async race,
etc.), citing both the Datadog failure history and the code analysis that support it, and name
the test file (and production file, if applicable) and the team that owns it.

## Domain Context

### Test Infrastructure

Backend integration tests use **Misk** (Faire's framework on Guice + JUnit). Key components:

- **`@MiskTest(startService = true)`**: Each test class gets its own Guice injector. Singletons are
  per-injector. Kotlin `object` declarations are JVM-level singletons shared across ALL test classes
  in the same JVM process.
- **`TestErrorAppender`** (`core/core-test-infrastructure`): Kotlin `object` (JVM singleton) that
  accumulates all ERROR-level log events across the JVM. Entries from one test are visible to all
  others in the same process.
- **`TestLogAppenderConfigurer`** (`misk-core/src/testFixtures`): JUnit 5 `BeforeEachCallback`.
  Read this file to understand which appenders are reset between tests and which are not.
- **`TestErrorAppenderWatcher`** (`misk-core/src/testFixtures`): JUnit 5 `AfterEachCallback`.
  Read this file to understand how error entries are drained and when the test is failed.
- When investigating TestErrorAppender contamination, always read these infrastructure files
  to understand the cleanup lifecycle — don't assume they work correctly.

### Datadog CI Visibility

Backend JUnit tests are indexed in Datadog CI Visibility with these conventions:

- **Test service**: Matches the **Gradle module directory name**, NOT always `backend`.

  | Gradle module directory | Datadog test service             |
  | ----------------------- | -------------------------------- |
  | `backend/backend-*`     | `backend`                        |
  | `messenger/`            | `messenger`                      |
  | `payments/`             | `payments`                       |
  | Other modules           | Use the top-level directory name |

- **Full test name format**: `<service>.<fully.qualified.ClassName>.<method name>`
  Examples:
  - `backend.com.faire.brand.BrandCatalogLocaleApiTest.admin user can update and get locale for another brand`
  - `messenger.com.faire.messenger.MessengerActionsV3Test.admin user cannot call ReadConversationV3Action`
- **Parentheses are stripped**: If a test method name has `()` (common in Kotlin/JUnit display names),
  Datadog stores it WITHOUT the parentheses. Always strip `()` before querying.
- **Index**: `citest` (not standard logs)
- **Key tool**: `datadog:get_datadog_tests_by_name` — requires the full name including the service prefix.
  Short method names or class-only names return zero results.
- **NOT e2e**: When using `datadog:get_datadog_tests_by_commit`, set `is_e2e: false` — the default
  (`true`) filters to Playwright tests only, excluding JUnit backend tests.
- **Zero-result troubleshooting**: If `get_datadog_tests_by_name` returns nothing:
  1. Double-check the service prefix (most common mistake — using `backend.` for a non-backend module)
  2. Ensure no trailing `()` in the method name
  3. Use `get_datadog_tests_by_commit` with a commit SHA from the Jira ticket as a fallback to
     discover the exact `full_name` Datadog uses

### Common Infrastructure Error Signatures

These patterns typically indicate infrastructure issues rather than test bugs, but always investigate
to confirm — trace the error to the production code and understand the test lifecycle:

- `EntityManagerFactory is closed` — background task vs test teardown race
- `Unable to create injector` / `BindingAlreadySet` / `MissingImplementation` — Guice wiring conflict
- `TestMigratorService [FAILED]` / `Expected to be healthy after starting` — service startup failure
