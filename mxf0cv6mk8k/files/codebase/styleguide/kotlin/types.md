# Types

## Prefer stronger types over primitives

For non-`private` functions, prefer using stronger types, e.g. `Long` -> `FaireMoney`,
wrapping primitive values into `value class` definitions
([Kotlin Documentation](https://kotlinlang.org/docs/inline-classes.html)) or
`data class` definitions.

When writing code, it is easy to write code utilizing primitives such as `String`, `Long`
and `Int` to represent values. However, when we start to use more complex
applications, we run into problems:

1. Semantics: `amount: Long` becomes difficult to understand the value stored within
   `amount`, is it cents, euros, dollars?
2. Validation: `valueBps: Long` could be a negative value and now must be checked on
   each usage
3. Type safety: Passing invalid values into a function is trivial and difficult to
   catch, e.g. `Long` could represent `BPS` or `cents`
4. Readability: When reading code, it is much easier to understand `File` rather than
   `String` when `String` can represent many types.

These conditions are of primary concern when sharing code between different classes and projects.

```kotlin
// Good
fun computeCommissionPercentage(amount: FaireMoney): Bps {}

@JvmInline
value class Bps(val bps: Long) {
  init { require(bps >= 0L) }
}

// Bad: Compiler does not help to discern what amount is passed, BPS value could be negative
fun computeCommissionPercentage(amountCents: Long): Long {}
```

**Note:** When using types that are serialized via `Gson` or `Hibernate`, prefer using
`data class` over `value class`. This is due to these libraries using Java reflection
and `value class` types are erased where possible.

### New type location

- Types should be defined as `nested` types within another class in most cases.
- For common types (e.g. `FaireMoney`, `Bps`), these should be located within `core` projects

## Typealias

`typealias` should not be used. In general they hurt readability, and using the type
that would have been aliased is easier to understand when navigating files for the
first time. They also provide no additional type safety. If we have a typealias
such as `typealias QUERY = String`, a `QUERY` object can be passed as a `String`,
and a `String` can be passed as a `QUERY`.

## Pair and Triple

Pair and Triple are good ways to represent generic pairs and triplets of values.
However, if a type parameter is repeated such as `Pair<String, String>` or
`Triple<Int, String, Int>` when used as part of a named functions signature, a
class should be used instead. A class should also be used if one of the generic
types is `Any`, such as `Pair<String, Any>`. This enforces naming the fields to
help with readability, and prevents confusing callers of the function by requiring
them to keep referencing the function body to see which component is the correct
one.

Note that this doesn't apply for local lambdas, so acceptable usages might look like:

```kotlin
val (firstName, lastName) = transactor.callPrimaryReadOnly { session ->
   val dbPerson = PersonQueries.findByToken(session, personToken)
   Pair(dbPerson.firstName, dbPerson.lastName)
}

assertThat(tables.map { Pair(it.namespace, it.name) }).containsExactlyInAnyOrder(
    Pair("production", "brands"),
    Pair("production", "brand_orders")
)
```

## Pair and To

When creating a destructureable pair in Kotlin, it is preferred to use the constructor
`Pair(a, b)` rather than the infix function `a to b`. The a to b operator can be
used to create a Pair instance, but it is not as readable as using the Pair
constructor.

However, when creating keys for a map, it is recommended to use the `to` function for
readability, e.g. `mapOf("key" to "value")`.

Example usages:

```kotlin
// Good
val myPair = Pair("hello", 42)
val anotherPair = Pair(3.14, true)
val (a, b) = Pair(a, b)

// Good
fun getNameAndAge(name: String, age: Int): Pair<String, Int> {
  return Pair(name, age)
}

// Good
val myMap = mapOf("key1" to "value1", "key2" to "value2")

// Good
val cities = listOf(City("TOR", "ON"), City("MTL", "QC"))
val cityToProvince = cities.associate { it.city to it.province }

// Bad
val (a, b) = "foo" to "bar"
val a = "foo" to "bar"

// Bad
val myMap = mapOf(Pair("key", "value"))

// Bad
val cities = listOf(City("TOR", "ON"), City("MTL", "QC"))
val cityToProvince = cities.associate { Pair(it.city, it.province) }

// Bad
fun getNameAndAge(name: String, age: Int): Pair<String, Int> {
  return name to age
}
```

## Casting

Explicit casts should be used over implicit ones unless within an necessary expression.

```kotlin
fun foo(a: Long) {}

// Bad. Implicit cast using extraneous math operation.
val bar: Int = 10
foo(0L + bar)

// Good. Explicit cast.
val bar: Int = 10
foo(bar.toLong())

// Good. Implicit cast is part of a necessary expression.
val bar: Int = 10
val qux: Long = 5
foo(qux * bar)
```
