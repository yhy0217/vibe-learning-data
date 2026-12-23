---
name: split-test-classes
description: >
  Split an oversized Faire backend Kotlin test class into smaller independent
  test classes, one per class under test (API, action, handler or consumer),
  while preserving the same test layer and behavior. Use when asked to
  "split this test class", "break up a large test class", "separate tests by
  API", "organize tests by area", "make this test file smaller", or "move
  related tests into separate files". This skill is structural cleanup only:
  use `create-component-test` when converting integration tests to component
  tests, `kotlin-testing` for level selection, and `test-scenario` to speed up
  remaining integration tests.
metadata:
  id: cdeca3c2-e327-4d40-8a64-317f8d680a4f
  version: 5
  product_area: AI_TOOLS
---

# Split Large Test Classes by Class Under Test

Use this skill when the goal is to make a large backend Kotlin test file easier
to review and maintain by splitting it into focused test classes. The split
should preserve behavior: same source set, same test layer, same assertions, and
same code paths unless the user explicitly asks for a broader test refactor.

## Scope boundaries

This skill is for **structural decomposition**:

- Break one oversized test class into one class per class under test (SUT):
  API, action, handler or consumer.
- Keep each resulting class independently runnable.
- Keep only imports, injected fields, modules, constants, fixtures, and helpers
  used by that class.
- Create a shared `*TestUtils` file only for genuinely shared, stateless test
  helper code.

This skill is **not** for changing the test composition:

- Do not convert integration tests to component/unit tests just because the file
  is large.
- Do not delete tests as "redundant" unless the user also asked to reduce test
  count and you apply `kotlin-testing` MVIC guidance.
- Do not extract production logic for testability unless the user asks for that
  and you apply `refactor-extract-unit-tests`.
- Do not introduce nested test classes as a substitute for separate files.

## Success criteria

After the split:

1. Every new test class can run by itself with a targeted `--test_filter`.
2. No new class depends on another test class's `@BeforeEach`, mutable fields,
   injected services, companion state, or execution order.
3. Shared helper code is stateless and accepts dependencies as parameters when
   dependencies are needed.
4. Each file imports and injects only what it uses.
5. The PR description maps each original test method to its new class.

## Workflow

### 1. Read the original test class in full

Before moving code, inventory the whole file:

- Source set and project (`src/test`, `src/componentTest`, or
  `src/integrationTest`).
- Test framework annotations (`@MiskTest`, `FaireTestRule`,
  `FairePersistenceTestRule`, `@RunJobs`, `@TagProductArea`, settings overrides).
- All test method names.
- All injected fields.
- All `@BeforeEach` / `@Before` setup and which tests actually use each setup
  path.
- Helper functions and constants, noting which tests call each helper.

Create a short grouping table before editing:

```markdown
| Original test method                      | New class            | SUT                                              | Shared setup needed?           |
| ----------------------------------------- | -------------------- | ------------------------------------------------ | ------------------------------ |
| `get order returns shipment details`      | `GetOrderApiTest`    | `GetOrderApi` (GET `/orders/{token}`)            | `createOrderWithShipment(...)` |
| `cancel order writes cancellation reason` | `CancelOrderApiTest` | `CancelOrderApi` (POST `/orders/{token}/cancel`) | No                             |
```

### 2. Choose grouping boundaries

Split along distinct SUTs, the production surface a reviewer already thinks in:

- **API / Action class**: `ProductsFromBrandApiTest`,
  `CancelOrderApiTest`, `AdminOrderRefundActionTest`.
- **Handler / consumer**: `InventorySyncJobHandlerTest`,
  `OrderPlacedConsumerTest`.

Don't split one SUT's tests into several classes by theme, method or area:
such splits raised total runtime and were folded back into one class.
How large one SUT's class may grow before it should be split is not settled;
if you split one anyway, say why in the PR description.

Avoid grouping by incidental setup ("tests that need a retailer") or assertion
shape ("all 404 tests"). Those groups make files look smaller but do not help
reviewers find the owner of a behavior.

### 3. Make each resulting class independent

Independence means a class has everything needed to run alone:

- Copy the required test rule / Misk module declarations into each class.
- Copy only the `@BeforeEach` setup that class needs.
- Prefer per-test local setup when only one method needs it.
- Keep product area tags and setting overrides on the class or method that uses
  them.
- Do not rely on static mutable state shared with another class.
- Do not create a base test class just to share injections or setup.

If two groups share 20 lines of setup but mutate it differently, duplicate the
small setup in each class. A little duplication is better than hidden coupling
between test files.

### 4. Trim imports and injections per file

Each new file should be smaller in both tests and dependencies:

- Move only injected fields that are used by that class.
- Move only constants and helpers used by that class.
- Remove unused imports after every move.
- Re-check whether a field can become local setup data.
- Avoid a "kitchen sink" module or fixture object that keeps all original
  dependencies alive.

This is the main review signal that the split improved maintainability. A new
class that still imports every helper and injects every collaborator from the
original file is not a useful split.

### 5. Use shared `TestUtils` only for stateless helpers

A shared helper file is appropriate for:

- Test data builders used by multiple resulting classes.
- Assertion helpers used by multiple resulting classes.
- Small constants that define shared scaffolding, not subject values.
- Functions that accept injected dependencies as parameters.

Keep `*TestUtils` files boring and dependency-free:

- Use `internal object FooTestUtils`.
- Do not add `@Inject lateinit var` fields.
- Do not store mutable state.
- Do not hide a full scenario setup that only one class understands.
- Do not create helpers for one caller; keep those private in that test file.

## Code examples

Before editing, read [`references/code-examples.md`](references/code-examples.md).
It contains concrete Kotlin examples for:

- Splitting one broad integration class into one class per API.
- Moving common builders into a stateless `internal object *TestUtils`.
- Avoiding base test classes that hide inherited injections and setup.

## Validation

Run the smallest checks that prove the split preserved behavior:

1. Run the original class before editing when feasible to establish a baseline.
2. Run every new class individually with a targeted `--test_filter`.
3. Run the whole test target for the affected package when the class had
   broad fixtures, shared setup, or `@RunJobs`.
4. Run changed-file lint.

Query or inspect the local `BUILD.bazel` file and run the matching test target
with the repository's standard Bazel config (see `run-bazel`), e.g.
`bazel test //<project>/path:{target} --test_filter='com.faire.foo.GetOrderApiTest'`
(find `{target}` via `bazel query //<project>/...`).

```bash
./tools/hooks/pre-commit-or-push-hook.sh commit
```

## PR description checklist

Include:

- Original class path and test count.
- New class list with grouping rationale.
- Mapping table from every original test method to its new class.
- Shared `*TestUtils` file, if added, and why each helper is shared.
- Confirmation that each new class was run independently.

Template:

```markdown
## Test split

Original: `orders/src/integrationTest/kotlin/com/faire/orders/OrderApiIntegrationTest.kt` (18 tests)

| New class            | SUT              | Original methods                                                                       |
| -------------------- | ---------------- | -------------------------------------------------------------------------------------- |
| `GetOrderApiTest`    | `GetOrderApi`    | `get order returns shipment details`, `get order hides internal notes`                 |
| `CancelOrderApiTest` | `CancelOrderApi` | `cancel order writes cancellation reason`, `cancel order publishes cancellation event` |

Shared helpers: `OrderApiTestUtils` contains stateless order builders used by both classes.

Validation:

- `GetOrderApiTest` ran independently
- `CancelOrderApiTest` ran independently
```

## Common mistakes

- Splitting alphabetically or by arbitrary chunks instead of by class under test.
- Keeping the original `@BeforeEach` in every new class.
- Moving all helpers into a giant `TestUtils` file without checking call sites.
- Creating a base class with all injections from the original file.
- Leaving unused injected fields because the class still compiles.
- Renaming test methods unnecessarily, which makes coverage mapping harder.
- Combining this structural split with behavior changes or layer conversion in
  the same PR.
