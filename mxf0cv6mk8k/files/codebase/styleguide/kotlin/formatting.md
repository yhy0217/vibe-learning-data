# Formatting

This section should be light since most formatting is enforced by Detekt.
As per the [readme](../readme.md) these should be removed when a Detekt rule is created.

## Function signature

When using multi-line function signatures, each parameter must be defined on its own
separate line.

```kotlin
// Good
fun createPerson(
  firstName: String,
  lastName: String,
  age: Int,
  spouse: Person?,
  children: List<Person>,
) {
  ...
}
```

Expression bodies should only be used when the entire expression fits on the same line
as the return type or the expression is either a `when` or single `if`-block. Otherwise,
use a block body with `return`. Never break the line after `=` to make an expression body fit.

We allow `when` and single-condition `if` statements as the use-case enables us to gain
immediate extra context when reading the function declaration. Context derives from
seeing results directly from a boolean condition in the `if` expression or a `when`
block.

For `when` and `if` expressions, they must have "lean" conditions and a "lean" body
for each branch to make it easy to grasp the entire expression. Each branch body
will fit on a single line -- otherwise extract a function. For longer
`if`/`else if`/`else` chains, use a `return`-block as they create a misleading
function declaration as the first condition no longer represents the entire decision
tree.

```kotlin
// Good
fun createHouse(address: Address): Person = Building(Type.HOUSE, address)

// Good
fun createPerson(
  session: TypedSession,
  firstName: String,
  lastName: String,
): DbPerson = PersonFactory.create(session, firstName, lastName, enrollInMarketingEmails = false)

// Good - Single simple expression
fun createFood(flavor: Flavor): Food = when(flavor) {
  SWEET -> IceCream()
  SALTY -> Chips()
  SPICY -> Taco()
}

// Good - Single, simple expression
fun createFoodIfSweet(flavor: Flavor): Food = if (flavor == SWEET) {
  IceCream()
} else {
  Taco()
}

// Good - Block body because the expression does not fit on the signature line
fun canBuyAlcohol(person: Person, store: Store): Boolean {
  return person.age >= store.region.drinkingAge && person.hasValidId && store.hasLiquorLicense && !store.isClosed()
}

// Bad - Line broken after `=` to keep an expression body that does not fit
fun canBuyAlcohol(person: Person, store: Store): Boolean =
  person.age >= store.region.drinkingAge && person.hasValidId && store.hasLiquorLicense && !store.isClosed()

// Bad
fun getFoodAvailable(building: Building) = Food.Builder()
    .name(building.cafeteria.foodstuffs.groupName())
    .available(building.cafeteria.foodstuffs.size + building.residences.refrigerators.sum { it.contents.size })
    .build()

// Bad - Multiple chains
fun createFoodIfSweet(flavor: Flavor): Food? = if (flavor == SWEET) {
  IceCream()
} else if (flavor == SALTY) {
  Taco()
} else {
  null
}

// Bad - Complex expressions, do not do it on a single line
fun getRunStatus(runOverview: EmailRunOverview?): EmailDetailsBasedOnRunStatus? = when {
  runOverview.fileIsInvalid == true -> {
    EmailDetailsBasedOnRunStatus(
        subject = "Your bulk upload could not be completed",
        summary = """
            We were unable to process your bulk upload for $brandName.
            No updates were made to your catalog
        """.trimIndent(),
        showDetails = false,
        status = "Failed",
    )
  }
  else -> null
}
```

Function signatures on expression body functions should contain an explicit return type
for anything other than `Unit` even though this is not required by the Kotlin
language itself. The purpose of this is to enable better compile and code editing
performance:

```kotlin
// Good
fun one(): Int = 1

// Bad
fun one() = 1

// Good
fun unit() = Unit

// Good
fun unit(): Unit = Unit
```

## Trailing Commas

Trailing commas should be used wherever possible. However, this need not be enforced in
human code review because of the toil/benefit ratio.
Unfortunately, there is an open bug preventing an automated solution
([adds-extraneous-comma-after-lambda](https://youtrack.jetbrains.com/issue/KTIJ-23068/ijkotlinallowtrailingcommaoncallsite-adds-extraneous-comma-after-lambda))
but when this is fixed, trailing commas will be enforced automatically.

Reference: [Kotlin 1.4 Trailing Comma](https://kotlinlang.org/docs/reference/whatsnew14.html#trailing-comma)

Ticket to reformat entire project: [KT-38903](https://youtrack.jetbrains.com/issue/KT-38903)

```kotlin
// Good. Trailing commas on multiline function.
fun myFunFun(
    foo: String,
    bar: Int,
    baz: Long,
) {
  // Good. Trailing commas on multiple line function calls.
  myBoringFun(
    foo,
    bar,
  )
  // Bad. Trailing commas should only be used where there are multiple lines.
  myCoolFun(bar, baz,)
}

// Good. Trailing commas on multiline constructor.
class myClassyClass @Inject constructor(
    private val thing: Thing,
    private val clock: Clock,
)

// Bad. Trailing commas should only be used where there are multiple lines.
fun myFunFun(foo: String, bar: Int, baz: Long,) {
}
```

## Long strings

When a string literal does not fit on one line, use a multi-line raw string with `trimIndent()`
instead of concatenating literals with `+`. The line breaks are kept in the resulting string.

```kotlin
// Good
description = """
  Pill-binding Dynamo loads that threw during lookup; the call still returns an
  empty/partial map, distinct from legitimate key-not-found misses.
""".trimIndent(),

// Bad
description = "Pill-binding Dynamo loads that threw during lookup; the call still returns an " +
  "empty/partial map, distinct from legitimate key-not-found misses.",
```

Annotation arguments and `const val` initializers must be compile-time constants, so they cannot
call `trimIndent()`; `+` concatenation is fine there.

## If-statements

Only use single-line if-statements for early exits, early returns, or when throwing exceptions

```kotlin
// Good. Early exit
if (person.age < AGE_OF_MAJORITY) return // Nothing left to do for minors

// Good.  Early return
if (person.age < AGE_OF_MAJORITY) return getIneligibleMessageForMinors()

// Good.  Throwing exception
if (person.age < AGE_OF_MAJORITY) throw NotEligibleException("Cannot sell alcohol to minors")

// Bad. Don't assign a variable with a single-line if-statement
if (person.age < AGE_OF_MAJORITY) ineligiblePerson = person

// Bad. Function call can only be used with early return
if (person.age < AGE_OF_MAJORITY) markPersonAsIneligible(person)
```

Always add an empty line after a single line if-statement. The only exception is for consecutive single line if-statements.

```kotlin
// Good. Empty line makes it obvious that the next line isn't connected to this if-statement
if (person.age < AGE_OF_MAJORITY) return // Nothing left to do for minors

submitOrder()

// Good.  Multiple single-line if-statements are allowed together
if (person.age < AGE_OF_MAJORITY) return getIneligibleMessageForMinors()
if (person.isNotActive) throw NotEligibleException("Person ${person.token} is not active")

submitOrder()

// Bad. Missing empty line after the single line if-statement
if (person.age < AGE_OF_MAJORITY) return // Nothing left to do for minors
submitOrder()
```

Multi-line if-statements should always have braces

```kotlin
// Good
if (person.isNotActive) {
  ineligiblePerson = person
}

// Bad. Braces are needed when using multiple lines
if (person.isNotActive)
  throw NotEligibleException("Person is not active")
```

When using `if` in an expression (as opposed to a statement), it's okay to have it on one line

```kotlin
val drink = if (person.age > AGE_OF_MAJORITY) "booze" else "juice"
```

When using `if` as a parameter, it must be on a single line. If it cannot comfortably
fit on one line (eg. 3+ branches, long variable names) then it must be extracted to
a `val`. The same guidance applies to `when` — since `when` expressions are always
multi-line they should never be used as parameters.

```kotlin
// Bad
settings.get(
  identifier = if (foo) {
    brandToken1
  } else {
    brandToken2
  },
  setting = MY_SETTING,
)

// Bad
settings.get(
  identifier = when {
    foo -> brandToken1
    else -> brandToken2  },
  setting = MY_SETTING,
)

// Good
settings.get(
  identifier = if (foo) brandToken1 else brandToken2,
  setting = MY_SETTING,
)

// Good
val identifier = when {
  foo -> brandToken1
  bar -> brandToken2
  else -> brandToken3
}
settings.get(identifier, MY_SETTING)
```

## takeIf

In general we prefer `if`/`else` instead of `takeIf`. `takeIf` can be used if it's
operating on a deeply nested value, though the `it` lambda parameter _must_ be
used.

```kotlin
// Good. Uses a nested value.
foo.bar.baz.takeIf { it.length > 1 }

// Bad. Doesn't operate on a nested value.
rowKey.takeIf { it.isValidTokenOf(TokenType.PRODUCT) }

// Bad. Doesn't use the it lambda parameter.
product.retailPriceCents.takeIf { isCurrencySupported }
```
