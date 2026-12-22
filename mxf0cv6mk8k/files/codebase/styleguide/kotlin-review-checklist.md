# Faire Backend Kotlin Review Checklist

As we continue to ramp, we want to establish proper patterns for clean and sustainable
code that's easy to read in order to reduce defect rates and maintain velocity.

## Required Changes

- [ ] Don't use non-private top-level values or functions to avoid namespace pollution
      (but extension functions are fine since they are scoped by their type)
- [ ] Don't declare a `private companion object` or `private` members inside a companion object.
      Companion objects are for sharing values outside the file; values used only in the file
      should be private top-level declarations within the file
- [ ] Don't use Java 8 streams. Replace with Kotlin sequences (eg. replace `toStream`
      with `asSequence`). These can be a pain to convert so they tend to stick around
      and are much less readable & safe
- [ ] Don't chain three or more sequence-compatible collection operations (like `filter`,
      `map`, or `flatMap`) without using `asSequence()`. See
      [styleguide/kotlin/collections.md](kotlin/collections.md#assequence)
- [ ] Don't use properties with custom getter / setter if there is a possibility for an
      exception or if it's not a constant-time operation
- [ ] Don't define extension functions inside of classes, even `private` ones. Define them at
      the top level, at the bottom of the file after the class (`private` if only used in that file)
- [ ] Always specify the function return type (except for `Unit`) as this reduces
      surprise defects and also affects compile times
- [ ] Use constructor injection for non-test classes
- [ ] Don't nest multiple scoping functions inside each other (`let` / `apply` / `run` /
      `with` / `also`)
- [ ] Don't use destructuring calls like `val (_, _, userId) = userSessionProvider.getOrThrow()`
      unless it's a simple fixed object like `Pair`. These are hard to read and hard to
      refactor.
- [ ] Make sure hibernate mapped nullable booleans have non null getters and setters.
- [ ] Don't use deprecated classes, functions, or properties — find and use the recommended
      replacement instead. The exception is deprecated proto fields that must still be set
      during a transition period for backward compatibility
- [ ] Make sure new/updated "non-obvious" hibernate queries that are not behind a setting
      have an `EXPLAIN` against Production data included in the PR. An example where an
      `EXPLAIN` is not necessary is when a query is added that clearly uses an index i.e
      `ProductQueries.findByToken(...)`

## Approve with comments (but definitely add a comment in the PR)

- [ ] Follow our [Kotlin style guide](/styleguide/kotlin/) (or [view in GitHub](https://github.com/Faire/backend/tree/main/styleguide/kotlin))
- [ ] New job queue names are plural (e.g. `retailers-compliance-request-emails`). Don't ask
      to rename existing queues. See [styleguide/kotlin/naming.md](kotlin/naming.md)
- [ ] Types are imported rather than referenced with fully qualified names (use import aliases for conflicts)
      (e.g. `import com.foo.Widget` then `Widget` in code, not `com.foo.Widget`; if two types collide,
      `import com.foo.Order` and `import com.bar.Order as BarOrder`; `BrandOrder.Status` is fine since nested types
      are not package names)
- [ ] Replace custom logic with standard library functions (eg. replace loop that looks
      for an element with `collection.find { condition }`)
- [ ] Collapse multiple collection operations when possible (eg. replace
      `items.map { it.priceCents }.sum()` with `items.sumOf { it.priceCents }`)
- [ ] Use the pre-defined extension functions when available (eg. replace
      `Token.of(retailerToken)` with `retailerToken.toToken()`, and
      `Token.of(value, TYPE)` with `value.toToken<TYPE>()`, and
      `DateTime(millis)` / `millis.let(::DateTime)` with `millis.toDateTime()` for epoch millis → `DateTime`)
- [ ] In domain-facing APIs, use `DateTime` (or the existing conversion extensions) instead of raw
      epoch millis; keep millis at wire and storage boundaries
- [ ] Replace null-check clutter with clean use of the safe-call (`?.`) and elvis
      (`?:`) operators (eg. `val email = request.email ?: throw badRequest("...")`)
- [ ] Replace string concatenation and string format with string templates (eg.
      `throw badRequest("retailer $retailerToken is very bad")`). When a string literal doesn't fit on
      one line, use a multi-line raw string (`"""...""".trimIndent()`) instead of `+` concatenation,
      except in annotation arguments and `const val` initializers.
      See [styleguide/kotlin/formatting.md](kotlin/formatting.md#long-strings)
- [ ] Use collection creation functions (eg. `listOf` / `setOf` / `mapOf` & mutable
      variants instead of `ArrayList` / `HashSet` / `HashMap` / `ImmutableList.of` /
      etc.).
- [ ] Replace if/else chains that have 3 or more conditions with `when`
- [ ] When a condition chains several boolean operations and is long or hard to read, extract
      parts of it into well-named local variables, so the expression is simpler and its parts have names.
      See [styleguide/kotlin/control-flow.md](kotlin/control-flow.md#complex-boolean-expressions)
- [ ] Don't use the non-null assertion operator (`!!`) in production code; use a non-null type,
      a smart cast, `?:` (with a default, `return`, or `throw`), or `requireRequestNotNull(...)`
      instead. `!!` is fine in tests. See
      [styleguide/kotlin/language-basics.md](kotlin/language-basics.md#non-null-assertions)
- [ ] When an entire function call (or declaration) doesn't fit on 1 line, each
      parameter must be on its own line (not sharing same line with opening / closing
      parenthesis)
- [ ] Use named parameters when calling methods with magic values like `null` / `true` /
      `false` / `0L` / etc.
- [ ] Omit arguments whose value equals the parameter's default. Pass it explicitly only when
      that specific value is load-bearing (e.g. a test that depends on exactly that value, so it
      shouldn't follow a future change to the default).
- [ ] Create entities (especially Hibernate `Db*` entities) by passing every value known at
      creation time through a constructor with required parameters, not by constructing the
      object and then assigning its `var`s: assigned fields can be forgotten, and their order
      around save/flush decides whether insert listeners see real values or defaults. Detekt
      already flags this inside an entity's `Factory` (`EntityFactoryShouldUseConstructor`) and
      flags public constructors on entities with a `Factory`
      (`EntityConstructorsShouldBeInternal`), so don't repeat those findings. Flag what detekt
      can't see: a new entity built field by field outside its `Factory`, a constructor that
      leaves creation-time values to be assigned afterwards, and a hand-written or implicit
      no-argument constructor on a new entity (the no-arg compiler plugin provides
      Hibernate's). Editing an existing entity through setters is fine.
      See [styleguide/kotlin/hibernate.md](kotlin/hibernate.md#factories)
- [ ] Use the least specific types that are needed (eg. prefer `List<Int>` over
      `MutableList<Int>`)
- [ ] Prefer a `List` parameter over `vararg`, and don't build an `Array` just to spread it into
      a `vararg`. See [styleguide/kotlin/functions-and-lambdas.md](kotlin/functions-and-lambdas.md#vararg-parameters)
- [ ] Don't name the lambda parameter when the entire lambda fits on the same line and
      `it` is clear enough. Using `it` is also preferred over method references
- [ ] Replace Guava pre-conditions with `check` (for state checking) and `require` (for
      parameter checking)
- [ ] Use a function expression body only when the entire expression fits on the same line as
      the signature (a lean `when` or single `if` is also fine); otherwise use a block body. Never
      break the line after `=`. See [styleguide/kotlin/formatting.md](kotlin/formatting.md#function-signature)
- [ ] Don't pass a lambda to `Logger` for a constant message or cheap metadata; use the plain
      `String` / `Map` overloads. See [styleguide/kotlin/logging.md](kotlin/logging.md)
- [ ] Use reified versions of functions when available (eg.
      `taskRunner.runTask<BrandAutoPayoutTask>()`)
- [ ] Don't use the `@Throws` annotation unless it's needed for Java interop (eg. if
      the Java call site attempts to catch a checked exception)
- [ ] Newline after early exit in function when using single-line if-statements
- [ ] A job and its handler share the same name and live in separate files: `FooJob` is
      handled by `FooJobHandler`, not a nested `FooJobHandler.Job`. See
      [styleguide/kotlin/jobs-and-handlers.md](kotlin/jobs-and-handlers.md)
- [ ] Feature flags for async work are checked where the job is published, not in its handler.
      See [styleguide/kotlin/jobs-and-handlers.md](kotlin/jobs-and-handlers.md#publishing-and-handling)
- [ ] Ensure that the appropriate documentation has also been changed. For example, if a
      PR changes the responsibilities of a public class, you should check that the
      top-level class comment has been updated as well
- [ ] Delete comments that restate the code. Keep only comments that explain the
      _why_. Specifically flag for removal: KDoc on private helpers whose method name
      already conveys the purpose, paragraph-long KDoc that duplicates an inline
      comment or a callee's docstring, class-level KDoc on test classes, and inline comments
      that narrate test scaffolding. See
      [styleguide/comments.md](comments.md#when-not-to-write-a-comment)

## Test specific (approve with comments)

- [ ] Test names should use back-ticks with spaces
      ``fun `missing email should throw bad request`()``. The only other allowed usage
      is for Java interop purposes
- [ ] Use the `with` function when asserting at least 2 things on the same object. Don't use `with`
      for a single assertion; assert directly instead
- [ ] Use `assertThat(elements).allSatisfy { ... }` instead of a `for` loop, `forEach`, or
      `allMatch { ... }` when the same assertions apply to every element.
      See [styleguide/kotlin/testing.md](kotlin/testing.md#use-allsatisfy-instead-of-looping-over-assertions)
- [ ] Use `@ParameterizedTest` instead of looping over inputs when the whole test runs once
      per input. See [styleguide/kotlin/testing.md](kotlin/testing.md#use-parameterizedtest-when-the-whole-test-runs-once-per-input)
- [ ] When a value is expected to exist, apply the non-null assertion operator (`!!`) as early
      as possible, where the variable is initialized, instead of asserting it is not null,
      using `?.`, or repeating `!!` at every usage
- [ ] Injected properties should be `private`
- [ ] A test double for a production interface is a `Fake*` in the owner module's `testFixtures`,
      not nested in a `*Test.kt` or in a production module's `src/main`
      ([kotlin-testing](../.agents/skills/kotlin-testing/SKILL.md))
- [ ] Use `StatefulFakeTokenGenerator` or `Token.generate<T>()` to create tokens in tests rather
      than hardcoded strings like `"b_asdf".toToken<BRAND>()`
- [ ] When asserting on a thrown HTTP/API exception, use the Faire extension assertions
      from `com.faire.api.*` (e.g. `isBadRequest()`, `isNotFound()`, `isUnauthorized()`,
      `isForbidden()`, `isConflict()`, `isUnprocessableEntity()`,
      `isServiceException(type)`) instead of
      `isInstanceOf(SomeException::class.java)`. The helpers also cover the wrapped
      `ApiException` + matching status code case and produce a clearer failure message.
      See [styleguide/kotlin/testing.md](kotlin/testing.md#prefer-the-faire-exception-extension-assertions-over-isinstanceofsomeexceptionclassjava)
