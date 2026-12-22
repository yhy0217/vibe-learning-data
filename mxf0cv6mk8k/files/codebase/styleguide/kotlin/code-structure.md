# Code Structure

- A file should contain at most 1 non-trivial class. A class is considered to be
  non-trivial if it contains any logic.
- If a trivial class is only needed by a single class then include it as a private
  top-level class in the same file where it's used.
- Define static values such as loggers and constants as private top-level values. If a
  static value is needed outside of the file then it should be defined in a companion
  object to avoid polluting the global namespace.

  - Companion objects exist to share values outside the file. Never declare a
    `private companion object`, and never declare `private` members inside a companion
    object. Private values should be top-level declarations within the file.

    ```kotlin
    // Good
    private val logger = Logger.getLogger(ProductArea.PAYMENTS)
    private const val MAX_BATCH_SIZE = 100

    class PaymentProcessor {
        // ...

        companion object {
            const val MAX_RETRIES = 3 // referenced from other files
        }
    }

    // Bad
    class PaymentProcessor {
        // ...

        private companion object {
            private val logger = Logger.getLogger(ProductArea.PAYMENTS)
            private const val MAX_BATCH_SIZE = 100
        }
    }
    ```

  - "Pseudo-constants" — static values that hold immutable data, but can not be defined
    with Kotlin's `const` keyword because they aren't a String or primitive type — should
    be treated the same as actual constants, including naming them with SCREAMING_SNAKE_CASE.
    A static value that holds an object with behavior, like a `logger`, is not a
    pseudo-constant: name it in camel case, as in the example above.

- The class contents follow this order:
  - Property declarations
  - Initializer block
  - Secondary constructors
  - Methods
  - Nested types (enums, data classes, sealed classes, etc)
    - The most visible types come first (public, internal, protected, private)
  - companion object
    - In case the companion object controls the parameters of the parameterized test, it
      should be at the top of the test above the `rule`, so that it's easier to notice
      that the test is parameterized and easier to see what values the parameters take
- Property ordering:
  - Group related properties together (eg. firstName & lastName).
- Method ordering
  - Place all public methods first.
  - Group related methods together when possible (public methods first is more
    important).
  - Order the methods starting with higher-level first such that higher-level methods
    call lower-level helper methods that are defined below.
- Parameter ordering
  - If there is a `session` parameter, that must be the first one.
  - Group related parameters together (eg. firstName & lastName).
- Unused Code
  - Unused code should be deleted. It shouldn't be kept around because "we might use it
    in the future", as that rarely happens. In the meantime, it increases compile times
    and adds cruft to the codebase. Unused code also means untested code, and are a
    great spot for bugs to occur. Ultimately, Git will remember what the code was, and
    if it turns out we actually did need it we should be able to recover fairly easily.
- Imports
  - Always use import statements rather than fully qualified type references in code.

```kotlin
// Good
import com.faire.model.User

val user = User("Alice")

// Bad
val user = com.faire.model.User("Alice")
```

- For nested types, decide based on whether the nested type name is self-describing:
  - If the name describes itself without the outer type (e.g., `MembershipState`), import it
    directly and use the short name.
  - If the name is generic without the outer type (e.g., `State`, `Type`, `Kind`, `Status`),
    keep the outer-type qualifier for clarity.

```kotlin
// Good — "MembershipState" is self-describing; import directly
import com.faire.proto.data.Membership.MembershipState

val state: MembershipState = member.state

// Good — "State" alone is ambiguous; keep the outer qualifier
import com.faire.proto.data.Membership

val state: Membership.State = member.state

// Bad — "State" without the outer qualifier is unclear
import com.faire.proto.data.Membership.State

val state: State = member.state  // what kind of state?

// Bad — outer qualifier is redundant when the name is already self-describing
import com.faire.proto.data.Membership

val state: Membership.MembershipState = member.state
```

- Import enum values when they are used repeatedly and importing would reduce the noise and verbosity of the code.

```kotlin
// Good
import com.faire.proto.data.Membership.State.ACTIVE

val isActive = member.state == ACTIVE

// Bad
val isActive = member.state == Membership.State.ACTIVE
```

- Import companion object constants when used directly. Don't import companion object
  functions; call them through the type name so the context stays visible at the call site.
  Detekt's `DoNotStaticallyImportObjectFunctions` flags the function imports.

```kotlin
// Good
import com.faire.payments.PaymentProcessor
import com.faire.payments.PaymentProcessor.Companion.MAX_RETRIES

val retries = MAX_RETRIES
val processor = PaymentProcessor.create(config)

// Bad
import com.faire.payments.PaymentProcessor.Companion.create

val retries = PaymentProcessor.MAX_RETRIES // when used many times
val processor = create(config)
```

- When there are naming conflicts, prefer import aliases over fully qualified references.
  Exception: for nested enum conflicts, prefer outer-type qualification over an import alias —
  inconsistently aliased types add mental overhead when the alias is not used everywhere.

```kotlin
// Good — import alias for class naming conflict
import com.faire.brands.model.Order as BrandOrder
import com.faire.retailers.model.Order as RetailerOrder

fun process(brandOrder: BrandOrder, retailerOrder: RetailerOrder) { ... }

// Good — outer-type qualification for nested enum naming conflict
val status: Brand.Status = brand.status
val status: Retailer.Status = retailer.status

// Bad
fun process(
    brandOrder: com.faire.brands.model.Order,
    retailerOrder: com.faire.retailers.model.Order,
) { ... }
```

- Only use fully qualified references as a last resort when aliases would be genuinely
  confusing (e.g., a heavily overloaded name where the package context aids readability).
