# Language

## Experimental features

Avoid using language features which are still marked as "experimental". This means avoiding
explicit opt-in with, such as `@OptIn(ExperimentalContracts::class)`. These language
features could be removed without notice in any version upgrade, at JetBrains'
discretion. If an experimental feature is used in our code base and is then dropped,
a Kotlin version upgrade is blocked until all usages are removed. You can read more
about feature stability levels in the [official Kotlin documentation](https://kotlinlang.org/docs/components-stability.html#stability-levels-explained).

The same applies to features that need a `-X` compiler flag: our Bazel toolchains set
`language_version = "2.4"` and pass no feature-enabling `-X` flags, so code must compile without them.

## Strings containing `$`

For string literals that contain a literal `$`, such as JSON schemas or templates, prefer multi-dollar
interpolation (`$$"""..."""`, interpolating with `$$name`) over `${'$'}` escapes.

## Handling missing values

Since Kotlin has nullability built into the type system, null is the recommended way of
representing a missing value.
Here are a couple articles by the architect of Kotlin coroutines regarding null:

- [Null is your friend, not a mistake](https://medium.com/@elizarov/null-is-your-friend-not-a-mistake-b63ff1751dd5)
- [Dealing with absence of value](https://medium.com/@elizarov/dealing-with-absence-of-value-307b80534903)

The following are the recommended ways of dealing with missing values:

Using a default value when missing:

```kotlin
val maxResults = request.maxResults ?: 100
```

A required value that's passed by frontend is missing:

```kotlin
val productToken = request.productToken?.toToken<PRODUCT>() ?: throw badRequest("Missing product token")
```

Verifying that a value that's passed by frontend is present without needing to directly use it:

```kotlin
// Note: Switch to using the Elvis operator and storing the value if you need to reference it again
requireRequest(request.productToken != null) { "Missing product token" }

doSomethingWithWrapperObject(request)
```

Using a value that should always be present unless there is a programming defect:

```kotlin
// Assume that this call site should always be present because of some previous logic
val age = computeAgeIfSomethingIsPresent() ?: throw AssertionError("Something to help us debug")
```

When trying to catch programming defects ensuring that a function parameter is not null:

```kotlin
// Good.  Change the parameter type to be non-nullable instead.
fun notifyFriend(friend: Person) {
  sendEmail(to = friend.emailAddress, message = "Hello")
}

// Bad! Don't try to do this!
fun notifyFriend(friend: Person?) {
  require(friend != null)

  sendEmail(to = friend.emailAddress, message = "Hello")
}
```

Bypassing a method body when a parameter is null:

```kotlin
// Good.  Only call the function when non-null.  Note that we're using the resulting value of let.
val enemy = friend?.let { convertFriendToEnemy(it) }

// Good.  For when we don't need to capture the result of the function call
if (friend != null) {
  convertFriendToEnemy(friend)
}

// Good.  Function has a single purpose as it never bypasses the expected action
fun convertFriendToEnemy(friend: Person): Person = knife.stab(friend, Location.BACK)

// Bad!  Function is multi-purpose as it sometimes bypasses the expected action
fun convertFriendToEnemy(friend: Person?): Person? {
  if (friend == null) return null

  return knife.stab(friend, Location.BACK)
}
```

The main red flag to look for is if we're skipping the function body when a parameter is
missing. However, note that it's perfectly fine to check the properties of a passed-in
parameter and then decide that nothing more needs to be done as long as the function
name still accurately represents the behaviour:

```kotlin
// Good. Checking that the expected ship date or scheduled order date is present on a brand order
// constitutes business logic
fun getFormattedShipDateOrNull(session: TypedSession, dbBrandOrder: DbBrandOrder): String? {
    val shipDateToFormat = dbBrandOrder.expectedShipDate ?: dbBrandOrder.scheduledOrderDate ?: return null

    return shipDateToFormat.format()
}
```

### Non-null assertions

Don't use the non-null assertion operator (`!!`) in production code. Use one of the patterns
above instead: a non-null type, a smart cast after a null check, or `?:` with a default, an
early `return`, or a `throw`. A failed `!!` throws a `NullPointerException` with no message,
while these patterns handle the missing case explicitly.

`!!` is fine in tests. When a test needs a value to be present before using it, apply `!!` where
the value is assigned instead of asserting `isNotNull()` first:

```kotlin
// Good
val brand = brandFetcher.findByToken(brandToken)!!
assertThat(brand.name).isEqualTo("Acme")

// Bad
val brand = brandFetcher.findByToken(brandToken)
assertThat(brand).isNotNull()
assertThat(brand!!.name).isEqualTo("Acme")
```

## Default Arguments

Function parameters with default values are a clean way to specify defaults and is preferred over function overloading.

Don't pass an argument whose value equals the parameter's default when that value is
incidental — if omitting it leaves behavior unchanged, omit it. Pass the value explicitly
only when that specific value is load-bearing: e.g. a test that depends on exactly that
value and therefore should not silently follow a future change to the default.

```kotlin
// Good
fun createPerson(name: String, isMarried: Boolean = false): Person {
  ...
}

// Bad.  This overloaded function should be combined with the next one
fun createPerson(name: String): Person {
  return createPerson(name, isMarried = false)
}

fun createPerson(name: String, isMarried: Boolean): Person {
  ...
}
```

Default values can be function evaluations to compute or create sub-components but should
NOT be used to create "parent" / higher-level entities as that wouldn't abide by the
principle of least astonishment.

```kotlin
// Good.  Default is the evaluation of calling the listOf() function
fun createPerson(
  name: String,
  children: List<Person> = listOf(),
): Person {
  ...
}

// Bad.  The retailer user is not a component or attribute of an order so it shouldn't have a default value
fun createOrder(
  retailerUser: RetailerUserTester = createRetailerUserTester()
): Order {
  ...
}
```

Default values don't have any special treatment for nulls (not related to the Elvis operator)

```kotlin
fun printMessage(message: String? = "Missing message") {
  println(message)
}

// Prints "null"
printMessage(null)
```

Caveats:

- Do NOT use default values for API endpoints since those are called from Java so they wouldn't work correctly.

## Named Arguments

Use the named argument syntax when calling a function with multiple parameters of the same
type, or when passing a literal value, unless the meaning of all arguments is
absolutely clear from context. If an argument is named, all the following arguments
need to also be named.

```kotlin
// Good. Literals are named and following arguments after a named argument are also named.
createDinosaur(name, period = JURASSIC, carnivorous = personWasEaten, canOpenDoors = true)

// Good. null is also a literal value, so it needs a named argument
upgradeWidget(defaults, additionalConfiguration = null)

// Okay. The context is clear.
logger.info("This is my log message")
```

See also: [Named argument usage for protos](protos.md#creating-proto-instances)
