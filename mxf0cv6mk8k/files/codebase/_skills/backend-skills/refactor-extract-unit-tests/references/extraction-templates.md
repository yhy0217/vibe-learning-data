# Extraction templates and code examples

Code-heavy templates for the `refactor-extract-unit-tests` workflow, kept
here so the SKILL.md body stays under the verifier line / word limits.
Read the matching SKILL.md section first; the templates here are the
filling-in-the-blanks form.

## Common extraction patterns

### Pattern 1: Calculation/transformation buried in service method

```kotlin
class OrderService @Inject constructor(
    private val transactor: Transactor,
    private val productService: ProductService,
) {
    fun calculateOrderTotal(orderToken: Token<ORDER>): Money {
        val order = transactor.callPrimary { session ->
            session.get<DbOrder>(orderToken)
        }
        val products = productService.getProducts(order.productTokens)

        // THIS IS THE PURE LOGIC - extract it
        var subtotal = Money.ZERO
        for (product in products) {
            val quantity = order.quantities[product.token] ?: 0
            subtotal += product.price * quantity
        }
        val discount = if (order.isBulk) subtotal * 0.1 else Money.ZERO
        val total = subtotal - discount
        // END PURE LOGIC

        return total
    }
}
```

### Pattern 2: Decision logic with multiple branches

```kotlin
class EligibilityService @Inject constructor(
    private val brandLoader: BrandLoader,
    private val settingsReader: SettingsReader,
) {
    fun isEligibleForPromotion(brandToken: Token<BRAND>): Boolean {
        val brand = brandLoader.load(brandToken)
        val settings = settingsReader.getSettings()

        // THIS IS THE PURE LOGIC - extract it
        if (!settings.promotionsEnabled) return false
        if (brand.createdAt > clock.now() - 30.days) return false
        if (brand.orderCount < 10) return false
        if (brand.category in EXCLUDED_CATEGORIES) return false
        return true
        // END PURE LOGIC
    }
}
```

### Pattern 3: Parsing/validation logic in job handler

```kotlin
class ProductImportJobHandler @Inject constructor(
    private val s3Client: S3Client,
    private val productService: ProductService,
) {
    fun handle(job: ProductImportJob) {
        val csvContent = s3Client.getObject(job.s3Key)

        // THIS IS THE PURE LOGIC - extract it
        val lines = csvContent.lines()
        val header = parseHeader(lines.first())
        val products = lines.drop(1).mapNotNull { line ->
            parseProductRow(line, header)
        }
        val errors = validate(products)
        // END PURE LOGIC

        if (errors.isEmpty()) {
            productService.saveAll(products)
        }
    }
}
```

## Extraction template

```kotlin
package com.faire.mymodule

private val BULK_DISCOUNT_RATE = BigDecimal("0.10")

/**
 * Calculates [describe what it calculates].
 *
 * Extracted from [OriginalClass] to enable unit testing of the calculation logic
 * independent of database access.
 */
internal class OrderTotalCalculator {

    /**
     * @param items The line items to calculate totals for
     * @param isBulk Whether this is a bulk order (eligible for discount)
     * @return The calculated order total with subtotal, discount, and final amount
     */
    fun calculate(items: List<OrderItem>, isBulk: Boolean): OrderTotal {
        val subtotal = items.sumOf { it.price * it.quantity }
        val discount = if (isBulk) subtotal * BULK_DISCOUNT_RATE else Money.ZERO
        return OrderTotal(
            subtotal = subtotal,
            discount = discount,
            total = subtotal - discount,
        )
    }
}

data class OrderTotal(
    val subtotal: Money,
    val discount: Money,
    val total: Money,
)
```

## Update the original class to delegate

```kotlin
class OrderService @Inject constructor(
    private val transactor: Transactor,
    private val productService: ProductService,
    private val orderTotalCalculator: OrderTotalCalculator,  // Inject the extracted class
) {
    fun calculateOrderTotal(orderToken: Token<ORDER>): Money {
        val order = transactor.callPrimary { session ->
            session.get<DbOrder>(orderToken)
        }
        val products = productService.getProducts(order.productTokens)

        // Delegate to extracted class
        val items = products.map { product ->
            OrderItem(
                price = product.price,
                quantity = order.quantities[product.token] ?: 0,
            )
        }
        val result = orderTotalCalculator.calculate(items, order.isBulk)
        return result.total
    }
}
```

## Data classes for inputs/outputs

When extracting logic, often you need to create data classes to represent
inputs and outputs cleanly. Don't pass raw maps or tuples — create explicit
types:

```kotlin
data class OrderItem(
    val price: Money,
    val quantity: Int,
)

data class OrderTotal(
    val subtotal: Money,
    val discount: Money,
    val total: Money,
)
```

Place these in the same file as the extracted class if they're tightly
coupled, or in a separate file if they're reused.

## Unit test template

```kotlin
package com.faire.mymodule

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.RELEVANT_AREA)
internal class OrderTotalCalculatorTest {

    private val calculator = OrderTotalCalculator()

    @Test
    fun `calculates subtotal from item prices and quantities`() {
        val items = listOf(
            OrderItem(price = Money.of(10), quantity = 2),
            OrderItem(price = Money.of(5), quantity = 3),
        )

        val result = calculator.calculate(items, isBulk = false)

        assertThat(result.subtotal).isEqualTo(Money.of(35))
    }

    @Test
    fun `applies bulk discount when order is bulk`() {
        val items = listOf(
            OrderItem(price = Money.of(100), quantity = 1),
        )

        val result = calculator.calculate(items, isBulk = true)

        assertThat(result.discount).isEqualTo(Money.of(10))
        assertThat(result.total).isEqualTo(Money.of(90))
    }

    @Test
    fun `no discount for non-bulk orders`() {
        val items = listOf(
            OrderItem(price = Money.of(100), quantity = 1),
        )

        val result = calculator.calculate(items, isBulk = false)

        assertThat(result.discount).isEqualTo(Money.ZERO)
        assertThat(result.total).isEqualTo(Money.of(100))
    }

    @Test
    fun `handles empty item list`() {
        val result = calculator.calculate(emptyList(), isBulk = false)

        assertThat(result.total).isEqualTo(Money.ZERO)
    }
}
```

## Output summary template

```markdown
## Refactoring Summary

### Extracted Classes

- `OrderTotalCalculator` — Calculation logic extracted from `OrderService`
- `OrderItem`, `OrderTotal` — Data classes for calculator inputs/outputs

### Worth-It Gate

| Extracted Class        | Criterion                                                                                     |
| ---------------------- | --------------------------------------------------------------------------------------------- |
| `OrderTotalCalculator` | Encodes a non-obvious invariant (10% `BULK_DISCOUNT_RATE`; documented only by the unit tests) |

### Unit Tests Added

- `OrderTotalCalculatorTest` (4 test methods)
  - `calculates subtotal from item prices and quantities`
  - `applies bulk discount when order is bulk`
  - `no discount for non-bulk orders`
  - `handles empty item list`

### Wiring Coverage

| Extracted Class        | Wiring test (class.method)                         | Inputs that route through it          |
| ---------------------- | -------------------------------------------------- | ------------------------------------- |
| `OrderTotalCalculator` | `OrderServiceTest.calculates total for bulk order` | bulk order with 3 items, mixed prices |

The wiring tests fail if `OrderService` stops calling `OrderTotalCalculator.calculate(...)`.

### Existing Integration Tests

All existing integration tests still pass.

### Coverage Notes

- Calculation logic is now covered by fast unit tests
- I/O behavior remains covered by integration tests
- Wiring (orchestrator → calculator call) is covered by the component tests above
- No coverage gaps introduced
```
