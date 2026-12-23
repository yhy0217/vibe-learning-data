# Kotlin Proto Params — Code Examples

## Named Parameters in Constructors

```kotlin
// ✅ Good — named params, all fields
Person(
  name = "Bob",
  age = 3,
)

// ✅ Good — single field still requires a named param
Order(token = orderToken)

// ❌ Bad — positional args (field order can change)
Person("Bob", 3)

// ❌ Bad — single positional arg is still a violation
Order(orderToken)
```

## Named Parameters in `.copy()`

```kotlin
// ✅ Good — named param in copy
bobPerson.copy(age = 30)

// ❌ Bad — positional arg in copy (no named param)
bobPerson.copy(30)
```

## Builder Pattern — NEVER Use

```kotlin
// ❌ Bad — Builder() (use named-param constructor instead)
val created = Person.Builder()
  .name("Bob")
  .age(3)
  .build()

// ❌ Bad — newBuilder() (use .copy() instead)
val updated = original.newBuilder()
  .status(Status.ACTIVE)
  .build()

// ✅ Good — named-param constructor for new instances
val created = Person(
  name = "Bob",
  age = 3,
)

// ✅ Good — .copy() with named param for modifications
val updated = original.copy(status = Status.ACTIVE)
```

## Narrow Exception: Search Response Builders

> ⚠️ **THIS IS AN EXCEPTIONAL CARVE-OUT. DO NOT ACCEPT BUILDER USAGE ANYWHERE ELSE.**
> The burden of proof is high: ALL three conditions must hold. If someone claims "memory concerns"
> outside of search response incremental assembly in `search/`, reject it.

The **only** accepted exception per `styleguide/kotlin/protos.md`:

```kotlin
// ✅ Acceptable ONLY for search response protos assembled incrementally in search/
// (each intermediate .copy() would allocate a new object; cumulative cost is real)
val response = SearchResponse.Builder()
response.addResult(result1)
response.addResult(result2)
// ...many more steps...
val built = response.build()
```

This exception applies **only** when ALL of the following are true:

1. The class is a **search response** proto (not a request, not an internal model)
2. The object is being **incrementally assembled** across multiple steps/calls
3. The code lives in the **`search/` module**

If any condition is not met — use named-param constructors or `.copy()`.

## gRPC-Generated Classes — Not Covered by This Skill

```kotlin
// ✅ Fine — gRPC-generated Java classes (do NOT extend Wire's Message)
// e.g. in ping clients
val request = PingRequest.newBuilder()
  .setToken(token)
  .build()
```

Wire proto classes extend `com.squareup.wire.Message`. gRPC-generated Java classes do not — they are
not subject to this skill's rules and may use `.newBuilder()` legitimately.
