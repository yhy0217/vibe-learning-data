# Scope Functions

## Apply

`apply` is useful here to conditionally change a stateful object in a fluent way. Without
this, we would have to create a builder variable, use an if statement to potentially
modify it, and return it.

```kotlin
return baseUrl.newBuilder()
  .addQueryParameter("brand", brandToken.id)
  .apply {
    if (mode != null) addQueryParameter("mode", mode.name)
  }
  .build()
```

However, consider using our simpler helper functions, `applyIf` and `applyIfNotNull`. In
this example,

```kotlin
return baseUrl.newBuilder()
  .addQueryParameter("brand", brandToken.id)
  .applyIfNotNull(mode) { addQueryParameter("mode", it.name) }
  .build()
```

Note: when using `applyIfNotNull` make sure to use `it` inside instead of the variable
name to avoid the need of a `!!`.

## With

The `with` function is a scoping mechanism to indicate that the following actions are
performed with a specific context.

- Only use `with` in tests — never in production code — because the additional
  complexity of rescoping `this` is not worth the syntactic sugar of avoiding
  repeated variable references
- Never nest `with` statements
- Avoid using `with` when only one action is being performed on the receiver
- Do not use the return value of the with function as that crosses the complexity
  barrier

```kotlin
// Good
with(brandOrder.incomingPayment) {
  assertThat(state).isEqualTo(State.COMPLETE)
  assertThat(amountCents).isEqualTo(4_42L)
}

// Bad: nested with statements
with(brandOrder.incomingPayment) {
  assertThat(state).isEqualTo(State.COMPLETE)
  with(instrumentLink) {
    assertThat(active).isTrue()
  }
}

// Bad: only 1 action on the receiver
with(brandOrder.incomingPayment) {
  assertThat(state).isEqualTo(State.COMPLETE)
}

// Bad: uses the return value
val incomingPaymentCurrency = with(brandOrder.incomingPayment) {
  assertThat(state).isEqualTo(State.COMPLETE)
  assertThat(amountCents).isEqualTo(4_42L)
  currency
}
```

This also helps avoid declaring another variable and naming it when the name doesn't add
special meaning. If the variable name can help convey information to the reader or
the variable will be reused later on then it is acceptable to define the variable.

```kotlin
// Good
with(getBrandOrderIncomingPayment()) {
  assertThat(state).isEqualTo(State.COMPLETE)
  assertThat(amountCents).isEqualTo(4_42L)
}

// Bad: declares a variable that doesn't convey additional information (assuming the variable isn't reused later in the function)
val brandOrderIncomingPayment = getBrandOrderIncomingPayment()
with(brandOrderIncomingPayment) {
  assertThat(state).isEqualTo(State.COMPLETE)
  assertThat(amountCents).isEqualTo(4_42L)
}
```

## Let

`let` allows you to capture a value and use it inside of a lambda.

- You should always use `it` inside of a lambda. It should always be passed to a function.
- Always use the return value from `let`, otherwise just use an `if`
- Never return inside of a `let`
- `let` should never be used on a nullable type, instead do `?.let`

```kotlin
// OK
var user: User?
val userThing = user?.let { Thing(it.name) }

// Don't:

// No returns inside of a let
retailer?.let { return it }

// You must use the return value from a let, use an if here instead
user?.let { updateState(it) }

// This let is unnecessary, use retailer?.token instead!
val retailerToken = retailer?.let { it.token }

// Just call Thing(user.name) if user is non-nullable
val user: User
user.let { Thing(it.name) }
```
