# Code examples for splitting test classes

These examples show the intended shape of a structural split. They are not
domain-specific templates; adapt names, modules, and helpers to the test class
you are splitting.

## Example 1: split by API and keep injections local

Before, one integration class tests unrelated APIs and injects everything:

```kotlin
@TagProductArea(ProductArea.ORDERS)
internal class OrderApiIntegrationTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder().build()

    @Inject private lateinit var getOrderApi: GetOrderApi
    @Inject private lateinit var cancelOrderApi: CancelOrderApi
    @Inject private lateinit var orderShipmentService: OrderShipmentService
    @Inject private lateinit var testClock: TestClock
    @Inject private lateinit var transactor: Transactor

    @Before
    fun setUp() {
        testClock.setNow(FIXED_NOW)
    }

    @Test
    fun `get order returns shipment details`() {
        val order = createShippedOrder(transactor)

        val response = getOrderApi.handle(GetOrderRequest(orderToken = order.token.id))

        assertThat(response.shipment?.carrierName).isEqualTo("UPS")
    }

    @Test
    fun `cancel order writes cancellation reason`() {
        val order = createCancelableOrder(transactor)

        cancelOrderApi.handle(
            CancelOrderRequest(
                orderToken = order.token.id,
                reason = "buyer_request",
            ),
        )

        assertThat(loadOrder(transactor, order.token).cancellationReason)
            .isEqualTo("buyer_request")
    }
}
```

After, the `GetOrderApi` class imports and injects only its own dependencies:

```kotlin
@TagProductArea(ProductArea.ORDERS)
internal class GetOrderApiTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder().build()

    @Inject private lateinit var getOrderApi: GetOrderApi
    @Inject private lateinit var transactor: Transactor

    @Test
    fun `get order returns shipment details`() {
        val order = createShippedOrder(transactor)

        val response = getOrderApi.handle(GetOrderRequest(orderToken = order.token.id))

        assertThat(response.shipment?.carrierName).isEqualTo("UPS")
    }
}
```

The `CancelOrderApi` class owns the clock setup because only its tests need it:

```kotlin
@TagProductArea(ProductArea.ORDERS)
internal class CancelOrderApiTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder().build()

    @Inject private lateinit var cancelOrderApi: CancelOrderApi
    @Inject private lateinit var testClock: TestClock
    @Inject private lateinit var transactor: Transactor

    @Before
    fun setUp() {
        testClock.setNow(FIXED_NOW)
    }

    @Test
    fun `cancel order writes cancellation reason`() {
        val order = createCancelableOrder(transactor)

        cancelOrderApi.handle(
            CancelOrderRequest(
                orderToken = order.token.id,
                reason = "buyer_request",
            ),
        )

        assertThat(loadOrder(transactor, order.token).cancellationReason)
            .isEqualTo("buyer_request")
    }
}
```

## Example 2: shared test utils accept dependencies explicitly

Use a helper when multiple resulting classes need the same setup or assertion:

```kotlin
internal object OrderApiTestUtils {
    fun createShippedOrder(transactor: Transactor): DbOrder {
        return transactor.callPrimary { session ->
            val order = OrderTestFactory.createOrder(session = session)
            OrderTestFactory.createShipment(
                session = session,
                order = order,
                carrierName = "UPS",
            )
            order
        }
    }

    fun assertOrderIsCancelled(order: DbOrder, reason: String) {
        assertThat(order.cancelledAt).isNotNull()
        assertThat(order.cancellationReason).isEqualTo(reason)
    }
}
```

Do not move injected fields into the helper:

```kotlin
// Bad: hidden DI and mutable state couple every split test class together.
internal object OrderApiTestUtils {
    @Inject lateinit var transactor: Transactor

    fun createShippedOrder(): DbOrder = transactor.callPrimary { session -> OrderTestFactory.createOrder(session = session) }
}
```

## Example 3: split shared setup instead of keeping a base class

Prefer a local test class plus stateless helpers:

```kotlin
internal class SearchApiTest {
    @Inject private lateinit var searchApi: SearchApi
    @Inject private lateinit var transactor: Transactor

    @Test
    fun `exact name match outranks popularity`() {
        val brand = BrandSearchTestUtils.createSearchableBrand(transactor, name = "June Home")

        val response = searchApi.handle(searchRequest(query = "June Home"))

        assertThat(response.brands.first().token).isEqualTo(brand.token.id)
    }
}
```

Avoid a base class that preserves the original class's coupling:

```kotlin
// Bad: every child inherits all modules, fields, and setup from the original file.
abstract class BaseBrandSearchTest {
    @Inject lateinit var searchApi: SearchApi
    @Inject lateinit var rankingService: RankingService
    @Inject lateinit var filteringService: FilteringService
    @Inject lateinit var transactor: Transactor
}
```

Base classes make the split look smaller while keeping the same hidden
dependencies. Use a shared `*TestUtils` object instead, or duplicate small setup.
