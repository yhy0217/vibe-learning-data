---
name: kotlin-testing
description: >
  Choose unit vs component vs integration coverage and write Kotlin tests that follow Faire
  conventions. Use whenever a feature adds or changes Kotlin tests, when planning tests for
  new backend behavior (endpoints, services, fetchers, handlers), when checking that a Kotlin
  refactor preserves behavior, when deciding which source set a case belongs in, when reviewing
  a PR that adds or changes tests, or when reviewing/fixing test assertions, naming, cache
  invalidation, annotations, or test injection.
  Do not use for proto-only or non-test feature edits. For converting an existing
  integration test to a component test, also load `create-component-test`.
paths:
  - "**"
file_review_triggers:
  - "**/src/test/**/*.kt"
  - "**/src/*Test/**/*.kt"
  - "**/src/testFixtures/**/*.kt"
scope_filter:
  paths:
    - "**/src/test/**/*.kt"
    - "**/src/*Test/**/*.kt"
    - "**/src/testFixtures/**/*.kt"
metadata:
  id: a3265b99-c0d8-40a1-9c24-764ffd8ac151
  version: 24
  product_area: BACKEND_TEST_INFRA
---

# Testing Conventions

## Choosing the test level (unit / component / integration / E2E)

Feature workflows must choose levels here before opening a test source set or copying nearby
tests. For component-test authoring mechanics use `create-component-test`.

Before writing tests, decide **which level** each case belongs to and **what it should look
like**. Push coverage to the cheapest level that can genuinely hold it: unit tests for pure,
naturally-isolable logic; component tests for behavior that needs real collaborators (an
integration test scoped to a sub-graph of the DI graph — the common case in the DI-heavy monolith, whose
realistic shape is a diamond, not a strict pyramid); and full integration tests kept to
**minimum viable integration coverage (MVIC)** — usually one happy-path test per ingress
point. Do not contort DI-heavy code into mock-heavy "unit" tests just to chase a
pyramid. Full pattern, per-level templates, examples, and the Fakes/Stubs (no Mocks) policy:
[reference-test-levels.md](reference-test-levels.md).

This calibration is for the monolith (the `backend/` tree, `//backend/...` in Bazel). In non-monolith services (`search/`,
`catalogs/`, extracted Misk services — separate folders in the same monorepo) the app graph
is small and cheap to boot, so the
component/integration distinction collapses into two classes — unit tests and **service
integration tests** (DI-backed, real collaborators). MVIC rationing isn't needed, though it's
still worth being intentional about which dependencies a test pulls in as suites grow. See
[reference-test-levels.md](reference-test-levels.md).

### Review Rules

Automated PR review runs this skill whenever a PR touches a Kotlin file in a test source set
(`src/test`, `src/integrationTest`, `src/componentTest`, `src/testFixtures`) via
`file_review_triggers`, and the matching `scope_filter: paths` globs hold it to those files — it never
comments on the production code changed alongside them. Both lists live in the frontmatter; when a new
test source set appears, add the glob to each.

Explicitly call out new integration tests that would be better suited as component or unit tests.

Flag any class declared in a `src/componentTest` or `src/integrationTest` file that implements a production
interface. Ask for a `Fake*` in `src/testFixtures` of the module that owns the interface, even when only one test
uses it. Also flag a new test double that is not named `Fake*`. Do not flag the placement or name of the exceptions
listed in the test-double placement rule below.

## Critical Rules (always apply)

- Route each case to the cheapest level that can hold it **without contorting the code**: naturally-isolable pure logic → unit tests; behavior needing real collaborators (DI-heavy dependencies, real DB) → component tests; ingress end-to-end → integration tests (MVIC). If a small rule extracts cleanly into a pure helper, prefer that and unit test it; if extraction would just be DI-dodging, keep it a component test rather than forcing a mock-heavy unit test. See [reference-test-levels.md](reference-test-levels.md).
- Test each behavior once, at the class that owns it. When logic lives in a class with its own tests, a caller's test needs only a happy path plus one case per branch the caller adds. Don't re-test shared validators or library behavior (Wire/Gson serialization, framework wiring); for a reused validator, one valid and one invalid input proves it is wired in.
- Prefer unit tests and component tests over integration tests. Only create integration tests when the behavior cannot be adequately covered by unit or component tests (e.g., testing real database interactions that are core to correctness).
- For monolith `*Api` / `*Action` ingress, keep HTTP wiring, request/response serialization, auth/capability rejection, and the basic happy-path response in integration tests; do not make the Api/Action class the component-test SUT. Component/unit-test the service or fetcher behavior below the ingress.
- Test doubles: use Fakes and Stubs only — Mocks are banned (state-based verification). MockK's mocking/interaction-verification imports are blocked by Detekt; use it for stubs (prefer `relaxed = true` for reusable doubles).
- Test-double placement: never put a class that implements a production interface in a component or integration `*Test.kt`, not even for its first use. Reuse an existing fixture of the interface. Otherwise add `@Singleton class FakeX @Inject constructor() : X, ResettableFake` to `src/testFixtures` of the module that owns `X` (for `core-retailers-api`, that is `core-retailers`), never to a production module's `src/main`. Exceptions, which also keep their names: `Fake*Test` classes, `Fake*` DTOs, framework adapter stubs, custom `Transactor` doubles, decorators that wrap a real implementation, doubles of third-party SDK interfaces, and subclasses of production classes (SUT subclasses included).
- Name every new test double `Fake*`, never `Stub*`, `Recording*`, or `NoOp*`, except for the placement exceptions above.
- A new `Fake*` can change what component-test auto-bind picks in other tests. See "Check auto-bind" in `create-component-test` §5.
- When same assertion or fetch operation is being used repeatedly, move it to a helper function
- Prefer not injecting `transactor` directly in tests. Where available, get or set the relevant data via helper classes (`TestSetupHelper`) or extension functions (`BrandUserTester`). Only avoid `transactor` if an equivalent helper abstraction already exists in the module — do not create new helpers just to satisfy this rule.
- Do not use property access syntax with assertion methods: use `isTrue()` not `isTrue`, `isNull()` not `isNull`
- Every assertion must be able to fail. Check that the test input reaches the branch you assert on (a default fixture value can short-circuit it), and that AssertJ picks the overload you mean: `isIn`/`isNotIn` with a `Map` argument treat the map as one element, so assert on `.keys` or use `containsKey`/`doesNotContainKey`. To check, break the production line and watch the test fail.
- Before deleting or trimming existing tests during a refactor or test consolidation, account for every distinct branch covered by the removed tests in the replacement suite so no fallback or edge-case coverage is dropped.
- **Pin behavior before refactoring.** If the old and proposed implementations can produce different
  observable outcomes for an input that no existing test distinguishes, add a focused test through
  an entry point already available on `main`. With pre-refactor production code, verify that it
  passes and fails under a targeted mutation that models the suspected drift. Put the new coverage
  in a prerequisite PR below the refactor, then run the same test unchanged after the refactor.
  Tell the human reviewing the work that the test passed against `main` and which targeted mutation
  made it fail. Follow the existing communication preferences for where to report this evidence.
- Use the `with` function when asserting at least 2 things on the same object. Do NOT use `with` for a single assertion — assert directly instead
- When the same assertions apply to every element of a collection, use `assertThat(elements).allSatisfy { element -> ... }`. Do NOT wrap assertions in a `for` loop or `forEach`, and do NOT use `allMatch { <boolean> }` — `allSatisfy` reports every failing element with its own assertion message. See [styleguide/kotlin/testing.md](../../../styleguide/kotlin/testing.md#use-allsatisfy-instead-of-looping-over-assertions).
- When a whole test (setup and assertions) runs once per input, such as a loop over `listOf(false, true)`, make it a JUnit 5 `@ParameterizedTest` with `@ValueSource`, `@EnumSource`, or `@MethodSource` so each input is reported as its own case. If only part of the test varies, split that part into its own test. See [styleguide/kotlin/testing.md](../../../styleguide/kotlin/testing.md#use-parameterizedtest-when-the-whole-test-runs-once-per-input).
- Inject `TestClock` instead of `Clock` in tests — this gives access to a fixed-time clock with `advance()` and other test-specific methods
- Use `TestCacheInvalidator` to invalidate caches in tests, NOT `clock.advance` (unless specifically testing expiration logic)
- Use separate `val` per update step in tests, never reassign a `var`
- Test classes use field injection (`@Inject lateinit var`); production classes use constructor injection
- Prefer flat test classes. Do not introduce `@Nested`, `inner class`, or `@RunWith(Enclosed::class)` patterns in new tests.
- Avoid `@WithLogLevel` in tests unless explicitly needed for log assertions or temporary debugging; remove it before merge.
- When asserting on a thrown HTTP/API exception, use the Faire extension assertions from `com.faire.api.*` (`isBadRequest()`, `isNotFound()`, `isUnauthorized()`, `isForbidden()`, `isConflict()`, `isUnprocessableEntity()`, `isGone()`, `isPreconditionFailed()`, `isTooManyRequests()`, `isUnavailable()`, `isUpgradeRequired()`, `isInternalServerError()`, `isNotImplemented()`, `isMultipleBadRequest()`, `isMultipleNotFound()`, `isServiceException(type)`, `isUnwrappedTypedServiceException<E>(type)`, etc.) defined in `ApiExceptionTestUtils.kt` and gRPC helpers in `GrpcApiExceptionUtils.kt`. Do NOT assert with `.isInstanceOf(BadRequestException::class.java)` / `.isInstanceOf(NotFoundException::class.java)` / etc. — the extensions also handle the wrapped `ApiException` + matching `statusCode` case, and surface a clearer failure message. For generic Throwables that have a dedicated helper (e.g. `IllegalArgumentException`, `NullPointerException`, `ArithmeticException`), prefer the matching extension (`isIllegalArgumentException()`, `isNullPointerException()`, `isArithmeticException()`).
- When direct tester/API calls exercise `SessionData` ownership helpers such as `checkUserOfBrand`, `checkUserOfRetailer`, or `checkEmployeeOrUserOf`, assert `.isSessionException()` rather than `.isUnauthorized()` unless the endpoint wrapper actually returns an HTTP Unauthorized shape.
- When no Faire helper exists for the exception type (e.g. a project-specific exception class), use the reified `isInstanceOf<T>()` extension from `com.faire.api` — `assertThatThrownBy { ... }.isInstanceOf<FooException>()` — instead of `.isInstanceOf(FooException::class.java)`. Never pass `SomeException::class.java` to AssertJ's `isInstanceOf` directly in Kotlin tests.
- Prefer **exact** exception messages: use `isBadRequest("exact message")`, `isIllegalArgumentException("exact")`, or `.hasMessage("exact")` — not `.hasMessageContaining(...)`. See [reference-exception-assertions.md](reference-exception-assertions.md) for the full catalog and decision tree.
- Store tokens as strong tokens (`Token<T>`); call `.id` only when passing to APIs, maps, or other code that expects strings. In tests, use `Token.generate<T>` to generate test tokens with the right prefix and that are strong-token valid.
- In test code, prefer `!!` over `?.` when the test flow and expectations make it clear a value should be present. Do not rewrite straightforward test assertions to safe-call chains.
- Do not use `@BypassElasticsearchQueryCountCheck` on tests where Elasticsearch is disabled (e.g `enableElasticSearch = false` or `installElasticsearchIndex = false`) — the query count check is already skipped when no index is created; use it only when ES is enabled but a specific test does not query it.
- An ES index is created whenever the test's module enables Elasticsearch (e.g. the default `TestCrmModule()`), even if the test never queries ES — so a database-only test in an ES-enabled class still trips the check. Don't assume a non-ES test is exempt; run it to confirm, or set `enableElasticSearch = false` when no test in the class queries ES.

## Flakiness gotchas

These three causes account for most flaky-test fixes in this repo. Check new and changed tests against each.

- **Cached injector (the default): never `.toInstance()` a test-class field.** JUnit builds a new test instance per method, but the injector (and every `.toInstance()` binding) is built once from the first method's fields. Later methods then stub or mutate a mock, fake, session container, or lambda the SUT never sees. Make each stateful double a `@Singleton @Inject`-constructed `ResettableFake` bound with `.to<>()` and injected into the test, and make `reset()` restore the seeded state (default teams, flags, snapshots), not just an empty one. Any new singleton fake that holds mutable state needs `ResettableFake`.
- **Assume concurrency.** Producers, rule runners (`runAllRulesConcurrently`), and executor-backed code call fakes from several threads at once, so a fake reachable from them must be thread-safe (`@Synchronized` or concurrent collections). Wait for async effects (metrics, jobs, background tasks) with a bounded poll that fails loudly on timeout, never a fixed `Thread.sleep`.
- **No ties in ordering.** Any sort used for pagination or "latest" needs a unique tiebreak. MySQL timestamps have 1-second precision, `TestClock` is frozen unless advanced, and tokens are random, so `id` is not insertion order. Advance `TestClock` between writes that need distinct timestamps, and do not assert list positions (`list[0]`) the code does not guarantee.

## Declarative configuration

Test behavior, logic, validation, or invariants—not static declarations. Do not add unit tests
that repeat assigned literals, such as consumer counts, deadlines, app groups, queue priorities,
or feature registrations.

When configurations differ, test a meaningful behavioral outcome instead. If none exists locally,
add no test; rely on existing validation, compilation, lint, and scoped tests.

Test configuration code only when it contains merge, fallback, derivation, or validation logic;
enforces registry-wide invariants; affects serialization or compatibility; or exposes an exact
value as an API contract.

## Exception assertions

Full catalog: [reference-exception-assertions.md](reference-exception-assertions.md)

```text
HTTP/API → status helper (isBadRequest, isNotFound, …) + message overload for exact text
gRPC     → isGrpcInvalidArgument("exact") or isGrpcNotFound("exact")
JVM      → isIllegalArgumentException(), isIllegalStateException(), …
Domain   → isInstanceOf<CustomException>()  (never ::class.java)
Service  → isServiceException(type) or isUnwrappedTypedServiceException<E>(type)
Cause    → hasCauseInstanceOf<T>() / hasRootCauseInstanceOf<T>()
```

## Test literals

- **Extract (scaffolding):** Values needed only to build or wire the test: IDs, tokens, generic counts, placeholder strings/numbers. Use `private const val` with generic names (`PRODUCT_TOKEN = "p_token"`) or derive from fixtures when possible (`items.first().token`). **Even when asserted** (e.g. “field X equals input Y”), extract if any other plausible value would test the same behavior.
- **Keep inline (subject):** Values whose **exact** amount matters: arithmetic, conversion, rounding, limits, edge cases. If changing the value changes _what_ is being tested, keep it in the test body.

**Rule of thumb:** Would another plausible value test the same behavior? **Yes** → extract. **No** → keep inline.

**Examples:**

- `BaseProductSlottingContextFactoryTest`: setup values are scaffolding; exact values don’t matter even when asserted as passed through → extract.
- Currency-conversion receipt tests: amounts, rates, and expected totals are the subject → keep inline.
