# Testing

## Choosing the test level

For choosing unit vs component vs integration (and monolith MVIC), see
[`.agents/skills/kotlin-testing/SKILL.md`](../../.agents/skills/kotlin-testing/SKILL.md) and
[`.agents/skills/kotlin-testing/reference-test-levels.md`](../../.agents/skills/kotlin-testing/reference-test-levels.md).

## AssertJ

### Import Assertion methods directly

```kotlin
import org.assertj.core.api.Assertions.assertThat

@Test
fun `one plus one should be two`() {
  assertThat(1 + 1).isEqualTo(2)
}
```

### Do not use property access syntax with assertion methods

Some AssertJ assertions like `isTrue()`, `isFalse()`, `isNull()` or `isNotNull()` can
prompt a IntelliJ warning telling you to:

> Use a getter method instead of property access syntax.

Which basically means to remove the parenthesis. However, this is incorrect because these
are assertions that might throw an exception so they should not be treated as
properties.

So do not remove the parenthesis:

```kotlin
  // good, it's clear that it's a function doing something
  assertThat(foo).isTrue()

  // bad; looks like a getter but actually does stuff
  assertThat(foo).isTrue
```

In fact, the default IJ configuration has been changed to not show this warning at all.

### Prefer the Faire exception extension assertions over `isInstanceOf(SomeException::class.java)`

When asserting on a thrown HTTP/API exception, use the Faire extension functions defined
in `com.faire.api.ApiExceptionTestUtils` (e.g. `isBadRequest()`, `isNotFound()`,
`isUnauthorized()`, `isForbidden()`, `isConflict()`, `isUnprocessableEntity()`,
`isGone()`, `isPreconditionFailed()`, `isTooManyRequests()`, `isUnavailable()`,
`isUpgradeRequired()`, `isInternalServerError()`, `isNotImplemented()`,
`isMultipleBadRequest()`, `isMultipleNotFound()`, `isServiceException(type)`,
`isUnwrappedTypedServiceException<E>(type)`). They:

1. Match both the thrown Misk/JAX-RS exception type **and** the wrapped
   `ApiException` with the matching status code, so the same test passes whether the code
   under test throws directly or via the endpoint wrapper.
2. Produce a clearer AssertJ failure message keyed off the helper name
   (e.g. `"isNotFound"`) instead of a raw class-cast comparison.
3. Compose with `.hasMessage(...)` via overloads like `isBadRequest(message)` and
   `isNotFound(message)`, so you don't need to chain `isInstanceOf(...)` with
   `hasMessage(...)` yourself.

```kotlin
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import org.assertj.core.api.Assertions.assertThatThrownBy

// Good
assertThatThrownBy { action.readChapter(MARKETING) }.isNotFound()

assertThatThrownBy { action.create(invalidRequest) }
    .isBadRequest("email is required")

// Bad — couples the test to a specific exception class and misses the
// wrapped ApiException case
assertThatThrownBy { action.readChapter(MARKETING) }
    .isInstanceOf(NotFoundException::class.java)

assertThatThrownBy { action.create(invalidRequest) }
    .isInstanceOf(BadRequestException::class.java)
    .hasMessage("email is required")
```

For generic JVM exceptions that have a dedicated helper
(`isIllegalArgumentException()`, `isIllegalStateException()`, `isNullPointerException()`,
`isArithmeticException()`, `isIllegalCurrencyException()`, `isPersistenceException()`),
prefer the helper for the same readability reasons.

### Use the reified `isInstanceOf<T>()` helper instead of `::class.java`

When no Faire helper exists for the exception type (e.g. a project-specific exception
class), use the reified extension from `com.faire.api`:

```kotlin
import com.faire.api.isInstanceOf

// Good — reified, no .class.java noise
assertThatThrownBy { foo() }.isInstanceOf<FooException>()

// Bad — passes a Class<*> token instead of using the reified extension
assertThatThrownBy { foo() }.isInstanceOf(FooException::class.java)
```

This applies anywhere a Faire helper is unavailable; in Kotlin test code, do not pass
`SomeException::class.java` to AssertJ's `isInstanceOf` directly.

### Use `allSatisfy` instead of looping over assertions

When the same assertions apply to every element of a collection, use
`assertThat(elements).allSatisfy { element -> ... }` instead of a `for` loop, `forEach`, or
`allMatch { ... }`.

`allSatisfy` checks every element and reports each failing element along with its own
assertion error. A loop stops at the first failure and does not say which element failed,
and `allMatch` only reports that a boolean predicate was false, without the expected and
actual values.

```kotlin
// Good
assertThat(options).allSatisfy { option ->
  assertThat(option.wholesalePrice!!.amountCents).isEqualTo(36_00L)
  assertThat(option.wholesalePrice!!.currency).isEqualTo("USD")
}

// Good — chain a size check on the same assertion
assertThat(tiles).hasSize(2).allSatisfy { tile ->
  assertThat(tile.product!!.isVisible).isTrue()
}

// Bad — stops at the first failure and does not identify the element
for (option in options) {
  assertThat(option.wholesalePrice!!.amountCents).isEqualTo(36_00L)
}

options.forEach { option ->
  assertThat(option.wholesalePrice!!.amountCents).isEqualTo(36_00L)
}

// Bad — failure message only says the predicate did not match
assertThat(options).allMatch { it.wholesalePrice!!.amountCents == 36_00L }
```

When each element needs different expectations, use `satisfiesExactly` (or
`satisfiesExactlyInAnyOrder`) with one lambda per element instead of indexing into the list.

### Use `@ParameterizedTest` when the whole test runs once per input

When a test repeats its entire setup and assertions for each of several inputs, such as
looping over `listOf(false, true)`, make it a JUnit 5 `@ParameterizedTest` with a source like
`@ValueSource`, `@EnumSource`, or `@MethodSource`. Each input then runs and is reported as its
own case, so a failure names the input that broke.

If only part of the test varies, split the varying part into its own test, or use
`allSatisfy` over just the inputs that share the same assertions.

```kotlin
// Good
@ParameterizedTest
@ValueSource(booleans = [false, true])
fun `backfill client is bound only when enabled`(bindBackfills: Boolean) {
  val bindingKeys = bindingKeysOf(TranslationClientModule(bindBackfills = bindBackfills))
  assertThat(bindingKeys.contains(BACKFILL_CLIENT_KEY)).isEqualTo(bindBackfills)
}

// Bad — the failure does not say which input broke, and later inputs never run
@Test
fun `backfill client is bound only when enabled`() {
  for (bindBackfills in listOf(false, true)) {
    val bindingKeys = bindingKeysOf(TranslationClientModule(bindBackfills = bindBackfills))
    assertThat(bindingKeys.contains(BACKFILL_CLIENT_KEY)).isEqualTo(bindBackfills)
  }
}
```

## Avoid reassign & assert

When updating an entity multiple times in a test, prefer saving each update in a separate
`val` rather than reassigning to a var. Reassigning to a single `var` is brittle
because deleting the `variable =` from the line would allow the test to pass, even if
the business logic changes.

This is an extension of the general principle to use `val` over `var` whenever `var` is unnecessary.

```kotlin
// Good
@Test
fun `use separate vals`() {
  val product = createProduct(...)

  val productWithManyPrices = addManyPrices(product)
  assertThat(productWithManyPrices.options.single().prices).hasSize(6)

  val productWithFixedPrices = removeInvalidPrices(product)
  assertThat(productWithFixedPrices.options.single().prices).containsExactly(...)
}


// Bad
@Test
fun `reassigning to var`() {
  var product = createProduct(...)

  product = addManyPrices(product)
  assertThat(product.options.single().prices).hasSize(6)

  product = removeInvalidPrices(product)
  assertThat(product.options.single().prices).containsExactly(...)
}
```

## Settings in tests: do not write redundant values

When a setting's desired value in a test is already its `defaultTestValue`, do not call
`settingsMutator.writeSingleValue(...)` for that value. Redundant writes add noise and make
tests harder to read without changing behavior.

Only write explicit overrides when the test needs a non-default branch.

```kotlin
// Good - no write needed because defaultTestValue is already true
@Test
fun `uses treatment behavior by default in tests`() {
  val result = subject.run()
  assertThat(result).isEqualTo(EXPECTED_TREATMENT_RESULT)
}

// Good - explicit override for non-default branch
@Test
fun `uses control behavior when setting is disabled`() {
  settingsMutator.writeSingleValue(MY_SETTING_260101, false)
  val result = subject.run()
  assertThat(result).isEqualTo(EXPECTED_CONTROL_RESULT)
}

// Bad - redundant write to same value as defaultTestValue
@Test
fun `redundant write example`() {
  settingsMutator.writeSingleValue(MY_SETTING_260101, true)
  val result = subject.run()
  assertThat(result).isEqualTo(EXPECTED_TREATMENT_RESULT)
}
```

## Testing Translations: Always hardcode English strings, but all other languages must use StringTranslator

Hardcoding non-English strings makes for brittle tests that break whenever the translation is updated.
English strings on the other hand only change when a dev changes them, so this doesn't
make tests unacceptably brittle and helps guard against accidental string changes by
developers.

```kotlin
// Good
assertThat(response.blurb).isEqualTo("I'm a hard-coded English string")
// Bad
assertThat(response.blurb).isEqualTo(
    stringTranslator.get("magritte.the_treachery_of_images")
)
// Good
assertThat(response.blurb).isEqualTo(
    stringTranslator.get(LocaleKey.FRENCH, "magritte.the_treachery_of_images")
)
// Bad
assertThat(response.blurb).isEqualTo("Ceci n'est pas une pipe")
```

## Do not use `clock.advance` to invalidate caches in tests

When writing a test that requires a cache to be invalidated to assert on up-to-date data,
use `TestCacheInvalidator` from the `core:core-cache:core-cache-test` module to
directly invalidate the specific cache by name instead of advancing time by the cache
expiry duration with the `TestClock`. Using `clock.advance` to invalidate caches:

1. Impairs readability since it relies on comments to explain why time is being advanced.
2. Introduces possibility of other side effects.
3. Is brittle since adjusting the TTL can cause random tests to fail.
4. Is susceptible to becoming dead code if the cache is removed.

**Note:** Do continue to use `clock.advance` if you're specifically testing how the unit
under test handles expired cache values.

```kotlin
// Good
@Test
@RunJobs
fun `only generate sample brands homepage carousel if GENERATE_SAMPLE_BRANDS_CAROUSEL_230105 is true`() {
  settingsMutator.writeSingleValue(GENERATE_SAMPLE_BRANDS_CAROUSEL_230105, false)
  refreshLayoutElements()

  assertThat(usaRetailer.pageLayoutNoForceRegen().layoutElements).noneMatch { it.type == SAMPLE_REQUEST_CAROUSEL }

  settingsMutator.writeSingleValue(GENERATE_SAMPLE_BRANDS_CAROUSEL_230105, true)
  cacheInvalidator.invalidateCacheWithUniquePrefix("LayoutCompiler.retailerHomepageCache")
  refreshLayoutElements()

  assertThat(usaRetailer.pageLayoutNoForceRegen().layoutElements).anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }
}

// Okay since we're specifically testing expiration logic
@RunJobs
@Test
fun `duplicate jobs are run if they're enqueued ten minutes apart`() {
  val brand = brandBuilderProvider.get().build()

  enqueue(brand)
  assertJobRan(brand)

  clock.advance(10, MINUTES)

  enqueue(brand)
  assertJobRan(brand)
}

// Bad
@Test
@RunJobs
fun `only generate sample brands homepage carousel if GENERATE_SAMPLE_BRANDS_CAROUSEL_230105 is true`() {
  settingsMutator.writeSingleValue(GENERATE_SAMPLE_BRANDS_CAROUSEL_230105, false)
  refreshLayoutElements()

  assertThat(usaRetailer.pageLayoutNoForceRegen().layoutElements).noneMatch { it.type == SAMPLE_REQUEST_CAROUSEL }

  settingsMutator.writeSingleValue(GENERATE_SAMPLE_BRANDS_CAROUSEL_230105, true)
  // advance time to invalidate cache
  clock.advance(2, TimeUnit.MINUTES)
  refreshLayoutElements()

  assertThat(usaRetailer.pageLayoutNoForceRegen().layoutElements).anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }
}
```

## Use `StatefulFakeTokenGenerator` or `Token.generate()` for tokens in tests

Never use hardcoded string literals to construct tokens in tests. Hardcoded tokens like
`"b_asdf".toToken<BRAND>()` are error-prone (wrong format, wrong prefix, accidental collisions)
and bypass the proper token construction utilities.

Use `Token.generate<T>()` when you just need a valid token with no statefulness requirement.
Use an injected `StatefulFakeTokenGenerator` when you need deterministic, incrementing tokens that are
reproducible across test runs (e.g. for snapshot tests or scenario-based tests).

Always store tokens as strong tokens (`Token<T>`). Call `.id` only when passing to APIs, maps,
or other code that expects strings — this keeps type safety and avoids accidental string misuse.

```kotlin
// Good — static helper, no injection required
val brandToken = Token.generate<BRAND>()
val userToken = Token.generate<USER>()

// Good — injected StatefulFakeTokenGenerator for deterministic tokens
@Inject
private lateinit var tokenGenerator: StatefulFakeTokenGenerator

val brandToken = tokenGenerator.generateToken<BRAND>()
val userToken = tokenGenerator.generateToken<USER>()

// Good — call .id only at the boundary (e.g. when building a Map<String, String>)
val productToken = Token.generate<PRODUCT>()
val metadata = mapOf("product_token" to productToken.id)

// Bad — hardcoded string tokens
val brandToken = "b_asdf".toToken<BRAND>()
val userToken = "u_USER1".toToken<USER>()

// Bad — storing .id loses type safety; keep the strong token and call .id only when needed
val productToken = Token.generate<PRODUCT>().id
val metadata = mapOf("product_token" to productToken)
```

## MockK: stubs only, no verification

When using MockK, only use mocks to provide stubs (return values, answers). Do not use
verification APIs like `confirmVerified`, `verifyOrder`, `verifySequence`, or `verifyAll`,
and do not use `verify` in integration or component tests. Verification-based tests are
brittle because they couple the test to implementation details (which collaborators were
called, how many times, in what order) rather than observable behavior.

Instead, assert on the output or side effect of the code under test. `verify` is permitted in
unit tests only when there is no observable output or side effect to assert on.

```kotlin
// Good — stub a dependency, assert on the result
val processor = mockk<PaymentProcessor>()
every { processor.charge(any()) } returns ChargeResult.SUCCESS

val result = subject.processOrder(order)
assertThat(result.status).isEqualTo(OrderStatus.PAID)

// Bad — verifying that a method was called
val processor = mockk<PaymentProcessor>()
every { processor.charge(any()) } returns ChargeResult.SUCCESS

subject.processOrder(order)
verify { processor.charge(order.total) }
```

## Always annotate test classes with `@TagProductArea`

Every test class must be annotated with `@TagProductArea` to ensure proper ownership
attribution. This annotation links test failures to the responsible team, which is
critical for routing alerts and maintaining accountability.

```kotlin
@TagProductArea(ProductArea.PAYMENTS)
class PaymentServiceTest {
  // ...
}
```
