---
name: refactor-extract-unit-tests
description: >
  Refactor production code to extract testable logic and add unit tests. Use this skill
  ONLY when the user explicitly asks to "refactor for testability", "extract logic and add
  unit tests", "make code more testable", or "separate logic from I/O". Do NOT invoke this
  skill for converting or deleting integration tests — use `create-component-test` and
  `kotlin-testing` for those. This skill focuses on refactoring production code first,
  then adding unit tests.
paths:
  - "**/src/integrationTest/**/*.kt"
  - "**/src/componentTest/**/*.kt"
metadata:
  id: 8c4d5e6f-7a8b-9c0d-1e2f-3a4b5c6d7e8f
  version: 6
  product_area: AI_TOOLS
---

# Refactor, Extract Logic, and Add Unit Tests

You are refactoring production code to extract testable logic into separate classes, then adding
unit tests for that extracted logic. This skill does NOT delete integration tests — converting
leftover integration tests is `create-component-test` work after this refactoring is complete.

## Why this matters

Integration tests are slow because they start full service graphs, connect to databases, run
migrations, and initialize event buses. Many integration tests are slow not because they _need_
all that infrastructure, but because the code they test **mixes pure logic with I/O**. When
business logic is buried inside a class that also reads from S3, publishes jobs, or writes to
the database, the only way to test it is to spin up the whole stack.

The solution is to **refactor the production code** to separate pure logic from I/O orchestration.
Once the pure logic is in its own class, it can be tested directly with fast unit tests. The
original class becomes a thin orchestrator that's still covered by integration tests, but now
those integration tests are testing wiring and I/O — not business logic.

This approach is more valuable than just converting integration tests to component tests because:

1. It improves the production code's design (separation of concerns)
2. Unit tests are faster than component tests
3. The refactored code is easier to understand and modify
4. Future developers can add logic tests without touching integration infrastructure

## When to use this skill vs. other testing skills

- **Use this skill** when integration tests exist and the production code mixes logic with I/O.
  The goal is to refactor production code, then add unit tests.
- **Use `create-component-test`** when you want to convert existing tests without
  changing production code — e.g., the logic is already well-separated but the tests use heavy
  infrastructure.
- **Use both skills in sequence** when you need comprehensive test improvement: first this skill
  to refactor and add unit tests, then `create-component-test` to convert remaining integration
  tests to component tests.

## Scope boundaries

This skill's output is ONLY:

1. New/expanded production classes with extracted logic
2. New unit tests for that extracted logic
3. Updates to original classes to delegate to the extracted logic
4. New component tests on the orchestrator when an extracted helper has no
   existing wiring coverage — see "Wiring coverage requirement" below

This skill must NOT propose:

- Integration test splitting
- `@RunJobs` auditing
- `@Before` tiering
- Integration test class restructuring
- Removal of integration tests

Those belong to `create-component-test` and `kotlin-testing`.

If the analysis reveals limited extraction opportunities, say so explicitly and describe only the
small wins that do exist. Do not backfill the plan with integration test structural improvements.

## Step 1: Analyze production code under test

Start from production code, then map back to tests.

1. **Identify the production classes under test.** Find the classes/methods the integration tests
   call into (directly or through API/actions).
2. **Read those production classes first.** Look for methods that mix pure decision/computation
   logic with I/O, such as:
   - Reads from or writes to databases (via `transactor`, `session`, Hibernate entities)
   - Calls external services (HTTP clients, gRPC clients)
   - Reads from or writes to S3, DynamoDB, Redis
   - Publishes jobs, events, or messages
   - Uses system resources (clock for current time, file system, etc.)
3. **Then map to integration tests.** Check which existing integration tests exercise that buried
   logic so you know what unit-test coverage to add after extraction.

For each relevant production method/logic area, classify it as:

- **EXTRACTABLE**: The test verifies logic that's buried in a class that also does I/O. Refactoring
  will allow unit testing.
- **ALREADY_PURE**: The test verifies logic in a class that's already pure (no I/O). Just add a
  unit test directly.
- **ORCHESTRATION_ONLY**: The test primarily verifies I/O orchestration (correct service called,
  correct data persisted, correct job published). **This is the signal to decompose along the
  SUT's seam in Step B**, because the behavior spans two seams and each is cheaper to test in
  isolation. The shape depends on what the orchestrator is:

  - **API** (API → validator → service → DB): extract the validator into an `internal object`
    and unit test every branch, then add a component test on the service method the API
    delegates to.
  - **Job** (orchestrator → publisher → `@RunJobs` → handler → DB): a component test on the
    publisher asserting the enqueued payload, plus a component test calling the handler
    directly and asserting the DB write.
  - **Event / async flow**: a service-side component test asserting the event payload plus
    a consumer-side component test asserting the resulting side effect.

  Leaving an orchestration-only test at the integration layer requires the flow it protects
  to meet `kotlin-testing` minimum viable integration coverage: it walks a significantly
  different code path than other flows on the surface, its failure mode is expensive
  (money movement, auth / IDOR, data leaks, unrecoverable state transitions), or its
  wiring cannot be covered by a component or unit test (for example, a runtime-configured
  publish → consumer handoff where a mocked publisher + direct handler would both pass
  while production fails at the handoff, or an interceptor chain that only runs in the
  full filter stack). A job on its own does not qualify: the retry / dead-letter
  lifecycle belongs to the job framework and the publisher / handler behavior decomposes
  into two component tests.

- **CROSS_MODULE**: The behavior is owned by a different module. Don't touch — that module should
  own its own tests and refactors.

**Create a plan table** before writing any code:

```markdown
| Production Method / Logic Area        | Representative Integration Tests | Classification     | Extraction Target     | Notes                                                                                                                                                          |
| ------------------------------------- | -------------------------------- | ------------------ | --------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `OrderService.calculateTotal()`       | `test order total calculation`   | EXTRACTABLE        | OrderTotalCalculator  | Math mixed with DB reads                                                                                                                                       |
| `OrderValidator.validate()`           | `test validation rules`          | ALREADY_PURE       | (none needed)         | Already separate class                                                                                                                                         |
| `OrderService.saveOrder()`            | `test order persistence`         | ORCHESTRATION_ONLY | (decompose in Step B) | Split per SUT shape: validator unit tests + service component test for an API; publisher + handler component tests for a job; equivalent split for event flows |
| `CatalogSyncFacade.syncAcrossModules` | `test full sync workflow`        | CROSS_MODULE       | (none)                | Owned by another module                                                                                                                                        |
```

### Checkpoint before coding

Present the classification table and extraction candidates to the user before writing any code.
If most tests are `ORCHESTRATION_ONLY` or `CROSS_MODULE` with few `EXTRACTABLE` candidates, say so
clearly. Do not proceed to extraction without confirming the scope makes sense.

### Limited opportunities guidance

- It's okay for the plan to have only 1-2 small extractions. A small, well-targeted extraction is
  better than no extraction.
- If there are zero `EXTRACTABLE` opportunities but there are `ALREADY_PURE` logic paths, report
  that explicitly and proceed with adding/expanding unit tests for those pure classes.
- If there are genuinely zero extraction opportunities and zero `ALREADY_PURE` opportunities (all
  code is thin orchestration or cross-module), report that finding and stop. Do not pivot to other
  techniques.

## Step 2: Identify extraction opportunities

For each `EXTRACTABLE` classification from Step 1, identify the pure logic that should be
extracted. Before listing patterns, apply the worth-it gate below — most failed PRs in this
workflow extract code that doesn't clear it.

### Worth-it gate (required before any extraction)

An extraction is worth doing only when the candidate logic meets **at least one** of:

1. **Multi-branch decision.** The function has ≥3 distinct branches the caller can land on
   (`when` arms, sequential `if` guards with different exception messages, ranking /
   eligibility rules with multiple conditions, parsing with multiple input shapes). A
   single-branch `if (x) throw` does not qualify.
2. **Reused.** The same logic is called from ≥2 production call sites today, or the
   extraction directly enables a second call site that's already in the plan.
3. **Encodes a non-obvious invariant.** A domain rule whose intent isn't apparent from the
   code (for example, "page size rounds down to a multiple of 4 to avoid showing a partial
   page on the featured-brands banner" — the invariant is the constant `4` and the rounding
   direction, neither of which the call site explains). The unit test on the extracted
   helper is the only place that documents the invariant.
4. **Consolidates a shared exception, logging, or metric path.** Multiple call sites would
   otherwise duplicate the same error message, log line, or counter increment.

If the candidate fails all four, **do not extract.** The right move is one of:

- Leave the production code alone. The reviewer will accept "no extraction here."
- Delete the integration test that was only there to assert this branch, after a
  cheaper component or unit test covers the same assertion.
- Rewrite the test as a component test on the orchestrator that exercises the branch
  directly through real collaborators.

#### Anti-examples (do NOT extract)

These are extractions reviewers have explicitly rejected as "overkill" or "strictly worse
than what existed before":

```kotlin
internal object MarkdownReturnEligibilityGate {
    fun validate(isMarkdownAllowanceFullyGranted: Boolean) {
        if (isMarkdownAllowanceFullyGranted) throw badRequest("...")
    }
}
```

Single boolean → throw. The unit tests enumerate `true` and `false`. The extraction adds
a file plus a test class, and the unit tests verify nothing the call site didn't already
make obvious. Same critique applies to:

- `fun shouldHide(p: String) = !p.startsWith(SHOWROOM)` (single `startsWith` call)
- `fun isInvalidBrandToken(t: String) = t.isEmpty()` (rejected inline as "Also overkill")
- `fun gate(a: Boolean, b: Boolean) { if (a && b) throw ... }` (truth table for `&&`)
- `fun getContentWidth(isMobile: Boolean) = if (isMobile) null else DESKTOP_XLARGE`
- Builder convenience wrappers around `Section(...).copy(style = ...)` whose unit tests
  re-assert the constructor arguments

### Composition vs step-by-step extraction

When the original integration test was protecting a **composition** of small pure steps
(for example, a ranking pipeline: build prioritized list → build sort-order map → filter
non-product-based → sort by index), extract the **composition as a single object** and
test the composite contract. Do not extract each step into its own helper with a
step-level unit test.

A step-level unit test on `buildSortOrderMap(prioritized, trending)` asserts that
`mapIndexed { index, x -> x to index }.toMap()` does what `mapIndexed` does. It does not
substitute for the integration test, because the integration test's assertion was about
the resulting order, not the intermediate map. The composite extraction (a single
`*Ranker` object whose unit test asserts the resulting order from realistic inputs)
replaces the integration coverage; the per-step extraction does not.

### Common extraction patterns

Three concrete examples — calculation buried in a service method, decision
logic with multiple branches, and parsing / validation in a job handler —
live in
[`references/extraction-templates.md`](references/extraction-templates.md)
→ "Common extraction patterns". Read those before extracting; they show
the "before" shape and the slice that should move to a pure helper.

### What makes good extraction boundaries

The extracted class should:

- Take **data** as input, not **tokens** or **loaders**
- Return **results** as output, not **persist** or **publish**
- Have **no** injected dependencies that do I/O
- Be **instantiable** without any DI framework (constructor takes only data or pure collaborators)

Good extraction:

```kotlin
class OrderTotalCalculator {
    fun calculate(items: List<OrderItem>, isBulk: Boolean): OrderTotal {
        // Pure computation
    }
}
```

Bad extraction (still coupled to I/O):

```kotlin
class OrderTotalCalculator @Inject constructor(
    private val productLoader: ProductLoader  // Still does I/O!
) {
    fun calculate(orderToken: Token<ORDER>): OrderTotal {
        val products = productLoader.load(...)  // Still fetching data
    }
}
```

## Step 3: Extract the logic into new classes

For each extraction opportunity, create a new production class:

### Naming conventions

- Name the extracted class after what it **does**, not where it came from
- Use suffixes that describe the responsibility: `*Resolver`, `*Validator`, `*Calculator`,
  `*Parser`, `*Transformer`, `*Evaluator`, `*Builder`, `*Gate`, `*Ranker`
- **Avoid meaningless suffixes: `*Utils`, `*Helper`, `*Logic`, `*Code`.** A class called
  `FooUtils` (or `FooLogic`, or `FooHelper`) says nothing about its responsibility — every
  class in the codebase is "logic" or "helps" something. Pick a name that tells the reader
  what the object decides or computes, e.g. `RetailerSignUpFieldResolver` instead of
  `RetailerSignUpUtils`, `CategoryPageVisualNavigationRanker` instead of
  `CategoryPageVisualNavigationLogic`. Reviewers will block PRs whose extracted classes
  end in any of these suffixes
- Place in the same package as the original class unless it's clearly reusable elsewhere
- For small pure helpers extracted from a service, prefer a dedicated `internal object` in a
  separate file (same package) over package-level `internal fun` declarations at the bottom
  of the service file
- Keep the original service private methods as delegating orchestration methods when helpful for readability
- When the helper is an `internal object`, call its methods through the object name (e.g.
  `OrderTotalCalculator.calculate(...)`) in both production code and tests; do not statically
  import them, so the context stays visible in diffs

| Original Class            | Extracted Logic          | New Class Name                   |
| ------------------------- | ------------------------ | -------------------------------- |
| `OrderService`            | Total calculation        | `OrderTotalCalculator`           |
| `EligibilityService`      | Eligibility rules        | `PromotionEligibilityEvaluator`  |
| `ProductImportJobHandler` | CSV parsing              | `ProductCsvParser`               |
| `ReviewWorkflowService`   | State transitions        | `ReviewStateTransitionValidator` |
| `RetailerSignUpService`   | Field derivation/checks  | `RetailerSignUpFieldResolver`    |
| `AttributionService`      | Dedup/merge attributions | `SignUpAttributionResolver`      |

### Extraction template

A complete `OrderTotalCalculator` template (extracted class with KDoc, the
updated `OrderService` that delegates to it, and the input / output data
classes) lives in
[`references/extraction-templates.md`](references/extraction-templates.md)
→ "Extraction template", "Update the original class to delegate", and
"Data classes for inputs/outputs". Use those as the filling-in-the-blanks
form.

## Step 4: Add unit tests for extracted logic

Create unit tests in `src/test/kotlin/` that test the extracted class directly:

### Unit test template

A complete `OrderTotalCalculatorTest` template — `@TagProductArea`
annotation, four test methods covering subtotal, bulk discount,
no-discount, and empty-list — lives in
[`references/extraction-templates.md`](references/extraction-templates.md)
→ "Unit test template".

### Test coverage guidelines

For each extracted class, ensure unit tests cover:

1. **Happy path**: Normal inputs produce expected outputs
2. **Edge cases**: Empty inputs, zero values, boundary conditions
3. **All branches**: Each `if`/`when` branch should have a test
4. **Error cases**: Invalid inputs throw appropriate exceptions (if applicable)

### Mapping integration test assertions to unit tests

Use the integration test assertions to guide what the unit tests should verify:

| Integration Test Assertion                         | Unit Test Coverage                              |
| -------------------------------------------------- | ----------------------------------------------- |
| `assertThat(order.total).isEqualTo(Money.of(100))` | Test calculation with those inputs              |
| `assertThat(result.isEligible).isTrue()`           | Test eligibility evaluator with qualifying data |
| `assertThat(errors).isEmpty()`                     | Test validator with valid data                  |
| `assertThat(errors).containsExactly(...)`          | Test validator with invalid data                |

## Step 5: Verify all tests pass

**Critical**: Verify that:

1. The refactored production code still works (existing integration tests pass)
2. The new unit tests pass
3. The extraction didn't change behavior

Run:

```bash
bazel test //project/...
```

If any test fails, fix the issue before proceeding. The refactor should be behavior-preserving.

## Step 6: Commit and validate

Commit the refactored production code and new unit tests together:

```bash
git add .
git commit -m "refactor(my-module): extract OrderTotalCalculator for unit testing

Extract pure calculation logic from OrderService into OrderTotalCalculator.
This separates business logic from I/O orchestration, enabling fast unit tests.

- Create OrderTotalCalculator with calculate() method
- Create OrderItem and OrderTotal data classes
- Update OrderService to delegate to calculator
- Add comprehensive unit tests for calculation logic

The integration tests still pass and verify the wiring/I/O behavior.
"
```

Run lint:

```bash
./tools/hooks/pre-commit-or-push-hook.sh commit
```

**Note**: This skill does NOT delete integration tests or recommend integration-test restructuring.
Keep any cleanup, conversion, or removal work in separate skills.

## Output summary

When you finish, summarize what was done. The PR description must include
five sections:

1. **Extracted Classes** — names and the original class each came from.
2. **Worth-It Gate** — table mapping each extracted class to the criterion
   it cleared.
3. **Unit Tests Added** — new test classes and method names.
4. **Wiring Coverage** — table mapping each extracted helper to the
   component / integration test that routes through it (see "Wiring
   coverage requirement" below).
5. **Existing Integration Tests** + **Coverage Notes** — confirm no
   regression and call out any coverage gaps.

A complete worked summary template lives in
[`references/extraction-templates.md`](references/extraction-templates.md)
→ "Output summary template".

## Common mistakes to avoid

1. **Extracting too little**: Don't just move one line of code. Apply the worth-it gate from
   Step 2 — multi-branch decision (≥3 branches), reused (≥2 call sites), encodes a non-obvious
   invariant, or consolidates a shared exception / log / metric path. A single boolean check, a
   one-line `?: throw badRequest(...)`, a `startsWith` / `isEmpty` wrapper, or an `if (a && b)
throw` (truth table for `&&`) does not clear the gate: each adds a file and a test without
   making the logic easier to read or check. When the candidate fails the gate, leave the production code alone or delete
   the integration test that was only there to assert the branch.

2. **Extracting too much**: Don't try to extract everything. Some code genuinely belongs together
   with I/O — e.g., retry logic around an HTTP call. Also avoid step-by-step extraction when the
   real assertion is on the composition: extract the composite object (a single `*Ranker` /
   `*Resolver` / `*Validator`) and test the composite contract, not each intermediate step. See
   "Composition vs step-by-step extraction" in Step 2.

3. **Creating test-only classes**: The extracted class should be production code in `src/main/`,
   not a test helper in `src/test/`. If it's worth testing, it's worth being a real class.

4. **Passing tokens instead of data**: The extracted class should receive data, not tokens that
   it needs to look up. The lookup should happen in the orchestrator.

5. **Forgetting to update the original**: After extracting, the original class must delegate to
   the extracted class. Don't leave duplicate logic.

6. **Over-mocking in unit tests**: The extracted class should be pure enough that it needs few
   or no mocks. If you need many mocks, the extraction boundary is wrong.

7. **Breaking existing tests**: Always verify the refactor preserves behavior by running existing
   integration tests before committing.

8. **Changing behavior under cover of a refactor**: This skill is behavior-preserving. Keep early
   returns, guard clauses, and short-circuit ordering exactly as they were; keep the order in
   which settings, providers, and collaborators are read; do not collapse branches even when they
   look redundant. If a behavior change feels worth making, ship it as a separate, clearly-labeled
   PR outside this stack so it can be reviewed on its own merits. Reviewers have caught P1 routing
   reorders and eager setting reads landed inside test-cleanup PRs — do not repeat that pattern.

9. **Changing the thrown exception type**: Preserve the exception type the call site observes.
   If the original code threw `ApiException.badRequest(...)`, the extracted helper must also
   throw `ApiException.badRequest(...)`. Do not throw `IllegalArgumentException` from the
   extracted helper just so the unit test can assert on a non-Faire type, then catch and
   rethrow at the call site to preserve the user-facing behavior. If the unit test cannot
   assert directly on the production exception, the extraction is wrong (extract differently,
   or skip it). For example, a one-line `?: throw badRequest(...)` once became five lines of `try { resolver.validate(...) } catch (IllegalArgumentException e) {
throw badRequest(e.message ?: ...) }` plus a separate file plus a unit test, and the
   reviewer flagged it as "strictly worse than what existed before."

10. **Leaving the orchestrator with no test that exercises the extracted call**: When you
    extract `XValidator.validate(...)` out of `XService`, you must verify that **at least one
    surviving test** (component or integration) calls `XService` with inputs that trigger the
    `XValidator.validate(...)` call. Unit tests on `XValidator` alone do not catch the
    regression where someone refactors `XService` and accidentally drops the call. Name this
    test explicitly under "Wiring test still in place" — see "Wiring coverage requirement"
    below. If no such test exists today, write one (typically a component test on the
    orchestrator) before deleting any integration assertion.

11. **Adding narrative comments**: Do not add paragraph-length comments above the original site
    of an extraction, do not annotate each line of the extracted class, and do not narrate test
    setup. Comments are warranted only when they explain non-obvious intent, trade-offs, or
    constraints the code itself cannot convey. When existing narrative comments survive an
    extraction unchanged, delete them in the same PR.

## Wiring coverage requirement

Every extraction must leave behind a **wiring test** — a component or integration test that
calls the orchestrator with inputs that route through the extracted helper. The wiring test
exists so that a future refactor that drops the call to the extracted helper fails CI.

A unit test on the extracted helper does not catch this. If `OrderService` stops calling
`OrderTotalCalculator.calculate(...)`, the calculator's unit tests still pass, the
total-calculation branch silently regresses, and the only thing that catches it is a
production incident or a code reviewer noticing the missing call.

For each extracted helper, record in the PR description:

| Extracted helper                | Wiring test (class.method)                                      | Inputs that route through it                       |
| ------------------------------- | --------------------------------------------------------------- | -------------------------------------------------- |
| `OrderTotalCalculator`          | `OrderServiceTest.calculates total for bulk order`              | bulk order with 3 items, mixed prices              |
| `PromotionEligibilityEvaluator` | `EligibilityServiceTest.applies promotion when brand qualifies` | brand with 30+ days, 10+ orders, eligible category |

The wiring test does not have to be at the integration layer — a component test on the
orchestrator with real collaborators is fine and usually preferred. The requirement is that
the test invokes the orchestrator (not the helper directly) with inputs that exercise the
extracted code path, and that the assertion would fail if the orchestrator stopped calling
the helper.

If no such test exists for an extracted helper, **add one** (or hold the extraction). Do not
extract code whose only test coverage is unit tests on the helper itself.
