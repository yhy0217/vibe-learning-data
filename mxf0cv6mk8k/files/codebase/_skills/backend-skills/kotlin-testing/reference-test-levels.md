# Test levels: unit, component, integration, E2E

> Distilled from the canonical [Refresh of Backend Testing Strategy](https://www.notion.so/faire/Refresh-of-Backend-Testing-Strategy-draft-37b2efb5c25a809eafbbd860cbd6f4a2).
> This is the **pattern to apply** when deciding what tests a change needs and what each
> one should look like. Bias toward the cheapest level that can hold the assertion.

Put each piece of coverage at the **cheapest level that can genuinely hold it**. Cheaper
tests run faster, flake less, and keep the merge queue moving, so prefer them whenever they
can still prove the behavior:

| Level                 | Source set                   | Cost       | Role                                                                    |
| --------------------- | ---------------------------- | ---------- | ----------------------------------------------------------------------- |
| **Unit**              | `src/test/kotlin`            | <50ms      | Pure logic, business rules, edge cases, combinatorics.                  |
| **Component**         | `src/componentTest/kotlin`   | ~100–200ms | Integration test wired from a sub-graph of the DI graph, no HTTP stack. |
| **Integration** (few) | `src/integrationTest/kotlin` | seconds    | Prove an ingress point works end-to-end. Minimal — see MVIC below.      |
| **E2E** (rare)        | frontend repo (Playwright)   | slowest    | Critical-path CUJs that cheaper tests can't cover.                      |

## Monolith vs. non-monolith services

These levels are calibrated for the **monolith** (the `backend/` tree,
`//backend/...` in Bazel), where booting the full app graph is expensive — which is _why_
component tests (a sub-graph of the DI graph) and MVIC rationing of integration tests matter
so much there.

In **non-monolith services** (e.g. `search/`, `catalogs/`, `crm/`, extracted Misk services —
separate service folders in the same monorepo), the graph is small and far less tangled, so
standing up the service's test module is cheap. The latency argument that separates "component" from "integration" largely
disappears, and the two collapse into effectively **two classes of test**:

- **Unit tests** — pure, naturally-isolable logic, no DI (same as everywhere).
- **Service integration tests** — DI-backed tests that wire the (small) service graph
  against real collaborators, whether they enter at the API/ingress level or inject a class
  directly.

In these services, don't agonize over the component-vs-integration label, and don't ration
DI-backed tests the way MVIC rations the monolith's integration tests. You don't need to
carve out a sub-graph up front to keep them fast — but stay intentional about which
dependencies each test pulls in as the suite grows, so booting the graph stays cheap. The
sub-graph discipline and the MVIC budget are tools for the monolith's cost problem, not goals
in themselves — write the service integration test that best expresses the behavior. The
unit-vs-DI split below still applies everywhere; the component/integration distinction below
is monolith-specific.

## The pattern: what to test at each level for a feature

Decide **what** needs testing before **how**. Planning tests early lets you shape the
design to be testable.

1. From the acceptance criteria, list the test cases needed to evaluate them.
2. Identify the critical flows and "must-not-break" requirements — security boundaries,
   correctness, money movement, idempotency, regulatory. These are the high-risk cases
   where the fidelity of a full integration test is warranted; everything else should aim
   for the cheapest level that can hold it.
3. Categorize each case and route it to the cheapest level that can hold it **without
   contorting the code**:
   - **Pure, naturally-isolable logic / edge cases → unit tests.**
   - **Behavior that needs real collaborators (DI-heavy dependencies, real DB) → component
     tests.** In the monolith this is the common case; in non-monolith services these are
     just service integration tests (see "Monolith vs. non-monolith services" above).
   - **Ingress-focused end-to-end flows → integration tests** (few — MVIC).
4. If a small rule is buried in a DI-heavy class and extracting it into a pure helper is a
   natural refactor, prefer that and unit test the helper. If extraction would only be
   bookkeeping — splitting the class apart just to dodge DI — keep it as a component test
   instead of forcing a mock-heavy unit test.

## Unit tests

Write unit tests for pure, easily-instantiated classes: comparators, scorers, validators,
calculators, request-shape checks, and any conditional/branching logic. They are the
cheapest level and the right home for logic that is **already** isolable — but reach for
them because the code naturally fits, not to satisfy a quota.

- **No Dependency Injection.** Dependencies must be directly constructable
  (`MyClass(Foo(), Bar())`). If you need DI to construct the SUT, it is not a unit test —
  and that is a signal it may belong in a component test, not that you must mock the graph.
- Validation and failure-path logic is often a good extraction candidate: pull the rule into
  an `internal object` (`*Validator`, `*Resolver`, `*Calculator`) and unit test every branch
  — when the extraction is a genuine simplification, not just DI-dodging.
- Prefer table-driven tests for rule/validation combinatorics.
- Keep stubbing minimal. A unit test that needs a wall of `mockk { every { … } }` to stand
  up its dependencies is usually telling you the SUT belongs in a component test.
- Example: [`OutOfBandParentEntityBumpConfigTest`](https://github.com/Faire/backend/blob/main/core/core-persistence/src/test/kotlin/com/faire/entity_version/child_entity/OutOfBandParentEntityBumpConfigTest.kt)
  — no injected behavior, setup and assertion are immediate.

To extract pure logic out of a DI-heavy service so it can be unit tested, use the
[refactor-extract-unit-tests](../refactor-extract-unit-tests/SKILL.md) skill.

## Component tests

A component test **is an integration test scoped to a sub-graph of the DI graph**: it wires
the SUT (typically **one production class**) and its real collaborators from a subset of the
application's Guice modules — the **smallest injector** that satisfies the SUT — rather than
booting the full app graph and HTTP/Action stack. Outbound dependencies are faked/stubbed; a
real DB is used where it matters.

This is the default home for query correctness, job/task behavior, and a class's behavior
against its real collaborators.

**Litmus test:** if the test reaches for `userTester` / any `*UserTester` to drive behavior,
it is exercising the full app graph through the HTTP/permission stack — that is a full
integration test, not a component (sub-graph) test. Inject the SUT directly instead.

**For full authoring mechanics** — rule selection (`FaireTestRule`,
`FairePersistenceTestRule`, `BackendComponentTestRule`, `@MiskTest`), choosing the smallest
injector, SUT naming, and module setup — use the **[create-component-test](../create-component-test/SKILL.md)** skill.

## Integration tests — ingress-focused (MVIC), very few per endpoint

Integration tests run code at the **user/ingress level** (APIs via UserTesters, jobs,
consumers) against real dependencies (MySQL/CRDB, Elasticsearch; Redis/Dynamo are
usually in-memory fakes). They give the strongest real-world signal but are expensive, so
keep them intentional.

**Minimum Viable Integration Coverage (MVIC)** — the default budget:

- **One happy-path integration test per ingress point** (API endpoint / job / consumer) to
  prove routing/auth + end-to-end integration works.
- Add additional integration tests **only** for distinct, high-severity behaviors (money
  movement, security boundaries, regulatory flows) that cannot be covered cheaply by
  unit/component tests.

Everything else that would have been an integration test should be a component or unit test.

### Infrastructure used in integration tests

- **TestModule per service** sets up clients against docker containers (e.g.
  `TestSearchAppModule`, `TestCatalogsAppModule`). The monolith is an exception: it exposes
  `FaireServiceTestModule` via `FaireBackendTestRule`.
- **UserTesters** mirror a user role (`RetailerUserTester`, `BrandUserTester`) with the
  right permissions, and call APIs through an in-memory HTTP proxy (no real network).
  UserTester extensions live in `testFixtures` projects so they can reach `internal` API
  classes and convert convenient types into request protos.
- **Test fixtures** create auxiliary entities directly in the desired state, bypassing
  production validation/side-effects. Use them in **most** tests (e.g.
  `RetailerUserTester.Factory.create`); only use the production flow
  (`...Factory.signUp`) in tests that cover the creation flow itself.
- **Test Scenarios** record expensive setup DB state and replay it across tests to cut
  runtime — see the [test-scenario](../test-scenario/SKILL.md) skill.

Example (UserTester-driven, monolith):
[`RealShipmentPickupsApiIntegrationTest`](https://github.com/Faire/backend/blob/main/backend/backend-shipments/src/integrationTest/kotlin/com/faire/shipments/RealShipmentPickupsApiIntegrationTest.kt).

### Parameterized tests in integration

`@ParameterizedTest` is **banned at the class level** in `integrationTest` — it multiplies
slow startup cost. The only exception is a 1:1 refactor PR gated by a feature flag. Apply
parameterization at the **test-function** level when needed. Unit/component tests have no
such restriction (they are fast).

To reshape an existing integration test class toward this pattern, load the matching
skill for the work you are doing: [create-component-test](../create-component-test/SKILL.md) to convert convertible
integration tests, [test-scenario](../test-scenario/SKILL.md) to speed remaining integration setup, and
[refactor-extract-unit-tests](../refactor-extract-unit-tests/SKILL.md) to extract pure logic.

## E2E tests — as required

Use for critical-path flows (CUJs / XP-critical) that cheaper tests can't cover. These run
in Playwright as part of the global E2E suite. Unlike the other levels, **E2E tests live in
the frontend repo, not in `Faire/backend`** — all backend PRs are still run through that
suite in CI. Keep them minimal.

## Test doubles: Fakes and Stubs only — no Mocks

Faire prefers **state-based** verification. **Mocks are banned**; use Fakes and Stubs.

| Type     | Purpose                        | Verification | Behavior                                              |
| -------- | ------------------------------ | ------------ | ----------------------------------------------------- |
| **Fake** | Working lightweight substitute | State        | Functional simplified impl (e.g. in-memory DB).       |
| **Stub** | Canned answers to calls        | State        | Returns pre-configured values for specific calls.     |
| **Mock** | _Verify specific interactions_ | Behavior     | **Banned** — brittle white-box coupling to internals. |

- **Fakes** are written by Faire engineers (they mimic real behavior). Prefer them for core
  components with many usages — the realism and reduced per-call setup pay off over time.
- **Stubs** can be created with [MockK](https://mockk.io/) for unit/component tests.
  MockK's mocking/interaction-verification imports are blocked by the
  [`DoNotImportMockKMockingFunctionality`](https://github.com/Faire/backend/blob/main/detekt-rules/src/main/kotlin/com/faire/detekt/internal/rules/DoNotImportMockKMockingFunctionality.kt)
  Detekt rule, except `verify`, which is allowed in unit tests but blocked in integration and
  component tests by
  [`PreventMockKVerifyImportsInIntegrationAndComponentTests`](https://github.com/Faire/backend/blob/main/detekt-rules/src/main/kotlin/com/faire/detekt/internal/rules/PreventMockKVerifyImportsInIntegrationAndComponentTests.kt).
  Prefer **relaxed** stubs for public/reusable doubles to avoid brittleness;
  strict is acceptable for a private one-off.

  ```kotlin
  import io.mockk.every
  import io.mockk.mockk

  val thingService = mockk<ThingService>(relaxed = true)
  every { thingService.foo() } returns "bar"
  // Unit test: pass it to the constructor.
  ```

  In a component test, bind the real implementation or a shared `Fake*`/`Noop*`/`Stub*` fixture
  first (`create-component-test` §5): a scripted `every { … }` whose value the assertions depend on
  is what reviewers send back. When a stub is right there, make it a `@Singleton` `ResettableFake`
  bound with `.to<>()`, not a test-class field bound with `.toInstance()` (see "Flakiness gotchas"
  in [SKILL.md](SKILL.md)).

## TDD-style workflow with coding agents

1. **Write the tests first** from the contract: what must pass, what should fail, what must
   never regress. Prefer table-driven tests for rules.
2. **Then implement**, iterating until all tests pass; keep tests stable through refactors.
3. **Start low in the pyramid.** Default to unit + component; add integration tests only at
   MVIC, and only beyond MVIC for distinct high-risk behavior.

## Related skills

- [create-component-test](../create-component-test/SKILL.md) — authoring mechanics for component tests (rule + injector choice),
  including converting an existing integration test.
- [refactor-extract-unit-tests](../refactor-extract-unit-tests/SKILL.md) — extract pure logic so it can be unit tested.
- [split-test-classes](../split-test-classes/SKILL.md) / [test-scenario](../test-scenario/SKILL.md) — speed up large/slow suites.
- `debug-test-failure` / `backend-rca-flaky-test` — diagnose failing or flaky tests.
