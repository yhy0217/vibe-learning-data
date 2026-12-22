# Functions and Lambdas

## forEach lambda

Prefer using a regular for loop instead, unless the receiver of forEach is nullable or forEach
is used as part of a longer call chain consisting of at least 3 methods including the
forEach. A chain with three or more sequence-compatible operations goes through a `Sequence`
(see [collections.md](collections.md#assequence)).

The stack traces of code using simple for loops is much simpler to understand than code using
the `forEach` lambda function.

In tests, do not loop over assertions with either form; use AssertJ's `allSatisfy` or a
`@ParameterizedTest` instead. See
[testing.md](testing.md#use-allsatisfy-instead-of-looping-over-assertions).

```kotlin
// OK
for (retailer in retailers.filter { it.name == "Andrew" }) {
  // Code
}

// OK because retailers is nullable
retailers?.filter { it.name == "Jeff" }?.forEach { retailer ->
  // Code
}

// Avoid because the chain consists of 2 methods including the forEach
retailers.filter { it.name == "Andrew" }.forEach { retailer ->
  // Code
}

// OK because the chain consists of 3 methods including the forEach
retailers
  .filter { it.name == "Jeff" }
  .map { it.address }
  .forEach { address ->
      // Code
  }
```

## vararg parameters

Prefer a `List` parameter over `vararg`. A `vararg` parameter is an `Array` inside the
function, so it usually ends up converted with `toList()`, and callers that already hold a
collection have to spread it with `*`. Never build an `Array` only to spread it into a
`vararg`; build a `List` from the start.

Keep `vararg` where an existing API requires it, such as Java interop, `StringTranslator`
format args, or mockk's `anyVararg()`.

```kotlin
// Avoid
private fun buildTiles(numProducts: Int) = buildTiles(*Array(numProducts) { productTile() })

private fun buildTiles(vararg tiles: ProductTile) = TilesWithBrands(products = tiles.toList())

buildTiles(productTile(), productTile())

// Good
private fun buildTiles(numProducts: Int) = buildTiles(List(numProducts) { productTile() })

private fun buildTiles(tiles: List<ProductTile>) = TilesWithBrands(products = tiles)

buildTiles(listOf(productTile(), productTile()))
```

## Extension Functions

Extension functions should only be visible in the scopes where they make sense in order
to avoid polluting the namespace for everyone else (and this also affects IntelliJ
autocomplete performance). For example, it would be bad to create a public "trade
show"-specific extension function on String since trade show capabilities are not
relevant everywhere Strings are (however toToken is a good example for a String
extension function). Note that it's perfectly fine to create a public extension
function on BrandOrder or some other custom type as those are automatically scoped
by that non-common type.

Extension functions must be defined outside of a class, at the file-scope level. Do not
define extension functions inside a class, regardless of visibility. If an extension function
is only used within one file, make it `private`.

By convention, we place them at the bottom of the file below any other classes or objects.

<!-- markdownlint-disable MD033 -->
<details>
<summary>Why is this part of our style?</summary>
Extension functions are roughly compiled from `fun Foo.extension(bar: Int): String {}` to
`fun extension(receiver: Foo, bar: Int): String{}`.

An extension function defined inside a class has two receivers: the extended type and the
enclosing class. This makes it ambiguous what `this` refers to, and gives the extension access
to the class's private state (such as injected dependencies), which it should not need. If the
logic needs the class's internals, write a regular member function that takes the value as a
parameter instead.

</details>
<!-- markdownlint-enable MD033 -->

```kotlin
:: File1.kt
// Good
class Foo @Inject constructor(
  private val stripeClient: StripeClient
) {
  fun doAThing(x: String) {
    stripeClient.find(x.toStripeCharge())
  }
}

private fun String.toStripeCharge() = StripeCharge("~~$this~~")

:: File4.kt

// Good
class Foo @Inject constructor(
  private val stripeClient: StripeClient
) {
  fun doAThing(x: String) {
    findStripeCharge(x)
  }

  // Needs one of Foo's properties, so it is a regular member function
  private fun findStripeCharge(x: String) = stripeClient.find(StripeCharge("~~$x~~"))
}

:: File2.kt

// Avoid
class Foo @Inject constructor(
  private val stripeClient: StripeClient
) {
  fun doAThing(x: String) {
    stripeClient.find(x.toStripeCharge())
  }

  private fun String.toStripeCharge() = StripeCharge("~~$this~~")
}

:: File3.kt

// Definitely avoid!
class Foo @Inject constructor(
  private val stripeClient: StripeClient
) {
  fun doAThing(x: String) {
    x.findStripeCharge()
  }
  // Uses one of Foo's properties, exposed as public.
  fun String.findStripeCharge() = stripeClient.find(StripeCharge("~~$this~~"))
}

```
