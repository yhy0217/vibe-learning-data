# Control Flow

## class vs. object

Use a `class` when one of the following conditions is true:

- More than one instance can exist.
- It is injected by a class via Guice.
- It has some form of state (ex. a cache).
- It accesses a resource that is not thread-safe.

Use an `object` in the following situations:

- It is a container for related constants (ex. date formats used in several places).
- It groups utility functions (ex. a query object for a database entity).
- It extends a class or implements an interface and has one global instance (ex. a Guice
  module that doesn't have constructor parameters).

## Early Exits

We generally prefer exiting functions early to having deeply nested code. If the entire
contents of a function are inside a conditional, for example, we prefer negating
the conditional and returning immediately and putting the contents of the function
below instead.

```kotlin
fun earlyExits(foo: String) {
  // Good. Exit the function immediately rather than nesting the contents
  if (foo == "foo") return

  for (fooCharacter in foo) {
    // Good. Avoid nesting in loops as well if the content would be completely inside a conditional
    if (fooCharacter == 'a') continue

    println(fooCharacter)
  }
}

fun nestingIsUncool(foo: String) {
  // Avoid nesting when an early exit could have been used.
  if (foo != "foo") {
    for (fooCharacter in foo) {
      // Avoid nesting when an early continue could have been used.
      if (fooCharacter != 'a') {
        println(fooCharacter)
      }
    }
  }
}
```

Avoid exiting functions early during assignment. If a certain value used in an
assignment results in an early exit check that value outside of the assignment.

```kotlin
fun earlyExits(foo: String) {
  // Good. Exit the function immediately rather than in the variable assignment
  if (foo == "foo") return

  val bar = if (foo == "bar") {
    "baz"
  } else {
    "qux"
  }
  println(bar)
}

fun returnDuringAssignment(foo: String) {
  // Avoid early exits within an `if` assignment
  val bar = if (foo == "foo") {
    return
  } else if (foo == "bar") {
    "baz"
  } else {
    "qux"
  }
  println(bar)
}

fun returnDuringAssignment(foo: String) {
  // Avoid early exits within a `when` assignment
  val bar = when (foo) {
    "foo" -> return
    "bar" -> "baz"
    else -> "qux"
  }
  println(bar)
}
```

## Guard Conditions in `when`

Prefer a guard condition (`is X if ...`) over nesting an `if` inside a `when` branch. Guards keep each
case on one line and still let the compiler check exhaustiveness on sealed types.

```kotlin
// Good
when (result) {
  is Result.Failure if result.isRetryable -> retry()
  is Result.Failure -> fail(result.error)
  is Result.Success -> complete(result.value)
}

// Avoid
when (result) {
  is Result.Failure -> if (result.isRetryable) retry() else fail(result.error)
  is Result.Success -> complete(result.value)
}
```

## break and continue in Lambdas

Inside an inline lambda such as `let` or `use`, `break` and `continue` apply to the loop that encloses the
call, not to the lambda. Use them for early exits from that outer loop instead of restructuring it.

```kotlin
for (order in orders) {
  order.retailer?.let { retailer ->
    if (retailer.isUnsubscribed) continue
    notify(retailer, order)
  }
}
```

They do not replace `return@forEach`: inside `forEach`, `continue` would skip to the next iteration of an
outer loop, or fail to compile if there is none. When a `forEach` needs an early exit, use a `for` loop.

## Complex Boolean Expressions

When a condition chains several boolean operations and is long or hard to read, extract parts
of it into well-named local variables. The names document what each part means, and the final
condition reads like a sentence.

```kotlin
fun shouldSendReminder(order: Order, now: DateTime): Boolean {
  // Good. Each part of the condition has a name
  val isAwaitingPayment = order.state == OrderState.PENDING && order.paidAt == null
  val isOverdue = order.dueAt?.isBefore(now) == true
  val canBeContacted = !order.retailer.isUnsubscribed && order.retailer.email != null

  return isAwaitingPayment && isOverdue && canBeContacted
}

fun shouldSendReminder(order: Order, now: DateTime): Boolean {
  // Avoid. The reader has to decode the whole expression to understand the intent
  return order.state == OrderState.PENDING && order.paidAt == null &&
    order.dueAt?.isBefore(now) == true && !order.retailer.isUnsubscribed &&
    order.retailer.email != null
}
```

When short-circuiting skips an expensive operand, extract it with `by lazy` so it is still
evaluated only when needed:

```kotlin
val hasOpenDisputes by lazy { disputeService.hasOpenDisputes(order) }

return isAwaitingPayment && isOverdue && !hasOpenDisputes
```

Boolean expressions must not have side effects, whether extracted or not. Perform the side effect
as its own statement before or after the condition.

Short, self-explanatory conditions like `user.isActive && !user.isDeleted` don't need extraction.

## Destructuring

Destructuring is a convenient way to break down objects into individual variables.
However, it should only be used with library-provided objects such as
[Pair and Triple](types.md#pair-and-triple) which will not have their definition changed.
Otherwise if the object being destructured has fields added, the code destructuring
the object may still compile but reference an incorrect field.

For example, suppose we have the following:

```kotlin
data class Foo(
  val x: Int,
  val y: Int,
)

val (a, b) = somethingThatReturnsFoo()
```

A later change to the code updates the `Foo` class.

```kotlin
data class Foo(
  val x: Int,
  val z: Int,
  val y: Int,
)
```

The destructuring will now reference `(Foo::x, Foo::z)` instead of the original intent of `(Foo::x, Foo::y)`.
