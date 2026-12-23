# Production Classes

This guide provides systematic approaches for splitting large production classes (services, APIs,
repositories, etc.) that exceed 1000 lines.

## Systematic Approach for Production Classes

For non-test classes (services, APIs, repositories, etc.):

## Step 1: Analyze the Class

Read the entire class and identify:

1. **Primary responsibility** - What is the main purpose?
2. **Secondary responsibilities** - What else is it doing?
3. **Natural boundaries** - Where can we split?
4. **Dependencies** - What does it depend on? What depends on it?

Create a TodoWrite checklist:

- [ ] Read and understand the large class
- [ ] Identify responsibilities
- [ ] Determine split strategy
- [ ] Extract first responsibility
- [ ] Update tests
- [ ] Verify functionality
- [ ] Repeat for remaining responsibilities

## Step 2: Identify Responsibilities

Look for these patterns that indicate separate responsibilities:

**Method Groupings:**

```kotlin
// Order creation methods
fun createOrder(...)
fun validateOrderRequest(...)
fun buildOrderEntity(...)

// Payment methods
fun processPayment(...)
fun calculateTotal(...)
fun applyDiscounts(...)

// Notification methods
fun sendOrderConfirmation(...)
fun sendShippingUpdate(...)
fun notifyBrand(...)
```

**Field Groupings:**

```kotlin
class OrderService(
    // Order dependencies
    private val orderRepository: OrderRepository,
    private val orderValidator: OrderValidator,

    // Payment dependencies
    private val paymentProcessor: PaymentProcessor,
    private val discountCalculator: DiscountCalculator,

    // Notification dependencies
    private val emailService: EmailService,
    private val pushNotificationService: PushNotificationService,
)
```

**Code Smells to Look For:**

- Many private helper methods for one area
- Fields only used by subset of methods
- Long if/when blocks handling different concerns
- Comments like "// Payment logic" or "// Validation section"

## Step 3: Choose a Split Strategy

### Strategy A: Extract Collaborator Classes

**When:** Class is doing multiple distinct things

**Before:**

```kotlin
class OrderService(
    private val orderRepository: OrderRepository,
    private val paymentProcessor: PaymentProcessor,
    private val emailService: EmailService,
) {
    // 400 lines of order creation
    fun createOrder(...) { }

    // 400 lines of payment processing
    fun processPayment(...) { }

    // 300 lines of notifications
    fun sendNotifications(...) { }
}
```

**After:**

```kotlin
class OrderService(
    private val orderRepository: OrderRepository,
    private val paymentService: PaymentService,  // Extracted
    private val notificationService: NotificationService,  // Extracted
) {
    // 400 lines - focused on order creation
    fun createOrder(...) {
        val order = buildOrder(...)
        orderRepository.save(order)
        paymentService.processPayment(order)
        notificationService.sendOrderConfirmation(order)
    }
}

// New file: PaymentService.kt
internal class PaymentService(
    private val paymentProcessor: PaymentProcessor,
) {
    fun processPayment(order: Order) {
        // 400 lines of payment logic
    }
}

// New file: NotificationService.kt
internal class NotificationService(
    private val emailService: EmailService,
) {
    fun sendOrderConfirmation(order: Order) {
        // 300 lines of notification logic
    }
}
```

### Strategy B: Extract Utility/Helper Class

**When:** Many static-like helper methods

**Before:**

```kotlin
class OrderService {
    // 800 lines of business logic

    // 300 lines of helper methods
    private fun formatCurrency(...) { }
    private fun parseAddress(...) { }
    private fun validateEmail(...) { }
}
```

**After:**

```kotlin
class OrderService(
    private val orderHelpers: OrderHelpers,  // Extracted
) {
    // 800 lines of business logic
}

internal class OrderHelpers {
    fun formatCurrency(...) { }
    fun parseAddress(...) { }
    fun validateEmail(...) { }
}
```

### Strategy C: Extract Value Objects/DTOs

**When:** Complex data transformation logic

**Before:**

```kotlin
class OrderService {
    fun createOrder(...) {
        // 200 lines building order data structure
        val order = Order(...)
        // 200 lines validating order
        // 200 lines processing order
    }
}
```

**After:**

```kotlin
class OrderService(
    private val orderBuilder: OrderBuilder,  // Extracted
) {
    fun createOrder(...) {
        val order = orderBuilder.buildFromRequest(request)
        // remaining logic
    }
}

internal class OrderBuilder {
    fun buildFromRequest(request: OrderRequest): Order {
        // 200 lines of building logic
    }
}
```

### Strategy D: Extract State Machine/Workflow

**When:** Complex state transitions

**Before:**

```kotlin
class OrderService {
    fun processOrder(...) {
        // 500 lines of state transition logic
        when (order.state) {
            PENDING -> handlePending()
            PROCESSING -> handleProcessing()
            // many more states
        }
    }
}
```

**After:**

```kotlin
class OrderService(
    private val orderStateMachine: OrderStateMachine,  // Extracted
) {
    fun processOrder(...) {
        orderStateMachine.transition(order, newState)
    }
}

internal class OrderStateMachine {
    // 500 lines of state transition logic
}
```

## Step 4: Execute the Extraction

### Create New Class File

```bash
# Create new file in same directory
touch path/to/NewExtractedService.kt
```

**Template for new class:**

```kotlin
package com.faire.orders

import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handles [specific responsibility].
 *
 * Extracted from OrderService to reduce complexity.
 */
@Singleton
internal class ExtractedService @Inject internal constructor(
    private val dependency1: Dependency1,
    private val dependency2: Dependency2,
) {
    fun mainMethod(...) {
        // Extracted logic
    }

    private fun helperMethod(...) {
        // Extracted helpers
    }
}
```

### Update Original Class

1. **Add dependency:**

   ```kotlin
   @Singleton
   internal class OrderService @Inject internal constructor(
       private val existingDep: ExistingDep,
       private val extractedService: ExtractedService,  // New
   ) {
   ```

2. **Replace inline code with delegation:**

   ```kotlin
   // Before
   fun createOrder(...) {
       // 200 lines of extracted logic
   }

   // After
   fun createOrder(...) {
       return extractedService.handleCreation(...)
   }
   ```

3. **Remove extracted methods:**

   - Delete private helper methods moved to new class
   - Remove unused fields/dependencies

### Update Module (if needed)

If using constructor injection, Guice will auto-wire. But if you need manual binding:

```kotlin
// In your module file
bind<ExtractedService>()
```

## Step 5: Update Tests

### Option A: Keep Tests with Original Class

If extracted class is purely internal implementation detail:

```kotlin
// OrderServiceTest.kt - no changes needed
// Tests still test through OrderService
```

### Option B: Add Tests for Extracted Class

If extracted class has significant logic:

```kotlin
// ExtractedServiceTest.kt
class ExtractedServiceTest {
    private val dependency1: Dependency1 = mockk()
    private val dependency2: Dependency2 = mockk()

    private lateinit var service: ExtractedService

    @BeforeEach
    fun setup() {
        service = ExtractedService(dependency1, dependency2)
    }

    @Test
    fun `test extracted functionality`() {
        // Arrange
        every { dependency1.someMethod() } returns expectedValue

        // Act
        val result = service.extractedMethod()

        // Assert
        assertThat(result).isEqualTo(expectedValue)
        verify { dependency1.someMethod() }
    }
}
```

## Step 6: Verify

```bash
# Run detekt to verify size reduction
bazel build //project/...   # builds everything under the tree, including Detekt lint targets (there is no separate ":detekt" target)

# Run tests (if we updated unit tests)
bazel test //project:test_target --test_filter='foo.bar.ChangedTest'   # find the exact target via `bazel query //project/...`

# Run integration tests (if we updated integration tests)
bazel test //project:integration_test_target --test_filter='foo.bar.ChangedTest'   # find the exact target via `bazel query //project/...`
```

## Common Patterns at Faire

### Pattern 1: Separate API from Business Logic

```kotlin
// Before: OrderApi.kt - 1200 lines
class OrderApi {
    @Post("/orders")
    fun createOrder(...) {
        // 800 lines of business logic
    }
}

// After:
// OrderApi.kt - 300 lines
class OrderApi(
    private val orderService: OrderService,
) {
    @Post("/orders")
    fun createOrder(...) {
        return orderService.createOrder(...)
    }
}

// OrderService.kt - 800 lines
internal class OrderService {
    // Business logic
}
```

### Pattern 2: Separate Queries from Commands

```kotlin
// Before: OrderService.kt - 1200 lines
class OrderService {
    // 600 lines of write operations
    fun createOrder(...) { }
    fun updateOrder(...) { }

    // 600 lines of read operations
    fun getOrder(...) { }
    fun listOrders(...) { }
}

// After:
// OrderCommandService.kt - 600 lines
internal class OrderCommandService {
    fun createOrder(...) { }
    fun updateOrder(...) { }
}

// OrderQueryService.kt - 600 lines
internal class OrderQueryService {
    fun getOrder(...) { }
    fun listOrders(...) { }
}
```

### Pattern 3: Separate by Entity Type

```kotlin
// Before: OrderService.kt - 1500 lines
class OrderService {
    // 500 lines for retailers
    fun createRetailerOrder(...) { }

    // 500 lines for brands
    fun createBrandOrder(...) { }

    // 500 lines for direct
    fun createDirectOrder(...) { }
}

// After:
// RetailerOrderService.kt - 500 lines
// BrandOrderService.kt - 500 lines
// DirectOrderService.kt - 500 lines
```

## Dealing with Shared Logic

If multiple extracted classes need common functionality:

### Option 1: Shared Dependency

```kotlin
internal class SharedOrderHelpers {
    fun commonValidation(...) { }
}

internal class OrderCreationService(
    private val helpers: SharedOrderHelpers,
) { }

internal class OrderUpdateService(
    private val helpers: SharedOrderHelpers,
) { }
```

### Option 2: Extension Functions

```kotlin
// OrderExtensions.kt
internal fun Order.validate() { }

// Used by both services
internal class OrderCreationService {
    fun create(...) {
        order.validate()
    }
}
```

### Option 3: Base Class (use sparingly)

```kotlin
internal abstract class BaseOrderService {
    protected fun commonLogic(...) { }
}

internal class OrderCreationService : BaseOrderService() {
    fun create(...) {
        commonLogic(...)
    }
}
```

## When to Use Baseline Instead

Sometimes splitting a class is not feasible in current scope:

**Valid reasons to baseline:**

- Splitting requires architectural changes beyond current effort
- Team consensus to handle in dedicated refactoring ticket

**How to baseline:**

```bash
# Regenerate the LargeClass entries, check `git diff` adds only the intended one,
# then confirm Detekt is clean:
scripts/detekt/regenerate_baselines.py --scope //project/... --rule LargeClass --bazel-arg=--config=remote_cache
git diff project/src/main/kotlin/detekt-baseline.xml
bazel build //project/... --config=remote_cache

# Create a follow-up ticket; the justification goes there (baseline entries can't hold one)
# Document: FD-XXXXX - Refactor LargeClass: OrderService
```

**Invalid reasons:**

- "Too hard"
- "Don't have time"
- "Not my problem"

## Checklist

Before considering the LargeClass fix complete:

- [ ] Analyzed class and identified responsibilities
- [ ] Chose appropriate split strategy
- [ ] Created new class files with proper naming
- [ ] Extracted logic to new classes
- [ ] Updated original class to use extracted classes
- [ ] Updated or created tests for extracted classes
- [ ] Ran detekt: `bazel build //project/...` (builds Detekt lint targets under the tree too)
- [ ] Ran tests: `bazel test //project:test_target` (find the exact target via `bazel query //project/...`)
- [ ] Verified class is now under 1000 lines
- [ ] Removed baseline entry for original file
- [ ] Utilize the `/kotlin-review` skill to review changes
- [ ] Committed changes with clear explanation

## Getting Help

If you're unsure how to split a class:

1. Ask the requester
2. Review similar classes in the codebase

## Remember

- Utilize the `/kotlin-review` skill to review changes
- Prefer composition over inheritance
- Keep classes focused on single responsibility
- Internal classes are fine - not everything needs to be public
- Tests are your safety net - keep them passing
- Small, focused classes are easier to understand and maintain
