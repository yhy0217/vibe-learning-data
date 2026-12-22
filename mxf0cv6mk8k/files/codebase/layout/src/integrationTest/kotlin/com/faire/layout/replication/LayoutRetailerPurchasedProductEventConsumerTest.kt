package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.orders.RetailerPurchasedProductEventConsumer
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutRetailerPurchasedProductEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `event with null retailerToken is ignored`() {
        val event = buildOrderItemEvent().copy(retailerToken = null)
        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.withoutIndexChecking {
                session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                    addEq(row.cid.productToken, event.productToken)
                }.set()
            }
            assertThat(dbRetailerPurchasedProducts).isEmpty()
        }
    }

    @Test
    fun `invalid state events are ignored`() {
        val invalidEvents = RetailerPurchasedProductEventConsumer.DO_NOT_CONSUME_STATES.map { state ->
            buildOrderItemEvent().copy(state = state)
        }
        val validEvent = buildOrderItemEvent()
        val allEvents = invalidEvents + validEvent

        eventBus.simulatePublishBatch(allEvents)

        transactor.callPrimaryReadOnly { session ->
            val productToken = session.withoutIndexChecking {
                createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { row ->
                    addIn(row.cid.productToken, allEvents.map { it.productToken })
                    project(row.cid.productToken)
                }.uniqueResult()
            }
            assertThat(productToken).isEqualTo(validEvent.productToken)
        }
    }

    @Test
    fun `processes each event in batch for same retailer and product`() {
        val baseEvent = buildOrderItemEvent()

        val firstEventTime = clock.currentDateTime()
        clock.advance(1, TimeUnit.HOURS)
        val secondEventTime = clock.currentDateTime()
        clock.advance(1, TimeUnit.HOURS)
        val thirdEventTime = clock.currentDateTime()

        // Create events where second is DELIVERED to prove it was processed
        val events = listOf(
            baseEvent.copy(
                version = 1L,
                state = OrderItem.State.WAITING_ON_ORDER,
                createdAt = firstEventTime,
                updatedAt = firstEventTime,
            ),
            baseEvent.copy(
                version = 2L,
                state = OrderItem.State.DELIVERED,
                createdAt = secondEventTime,
                updatedAt = secondEventTime,
            ),
            baseEvent.copy(
                version = 3L,
                state = OrderItem.State.SHIPPED,
                createdAt = thirdEventTime,
                updatedAt = thirdEventTime,
            ),
        )

        eventBus.simulatePublishBatch(events)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
                addEq(row.cid.productToken, baseEvent.productToken)
            }.set()

            with(dbRetailerPurchasedProducts.single()) {
                assertThat(purchaseState).isEqualTo(RetailerPurchasedProductPurchaseState.ORDERED)
                assertThat(lastOrderedAt).isEqualTo(thirdEventTime)
                assertThat(lastDeliveredAt).isEqualTo(secondEventTime)
            }
        }
    }

    @Test
    fun `event in PENDING_ORDER_ITEM_STATES creates row with purchaseState PENDING`() {
        val baseEvent = buildOrderItemEvent().copy(state = OrderItem.State.WAITING_ON_ORDER)
        eventBus.simulatePublish(baseEvent)

        transactor.callPrimaryReadOnly { session ->
            val product = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
                addEq(row.cid.productToken, baseEvent.productToken)
            }.uniqueResult()!!
            assertThat(product.purchaseState).isEqualTo(RetailerPurchasedProductPurchaseState.PENDING)
            assertThat(product.lastPendingAt).isEqualTo(baseEvent.createdAt)
        }
    }

    @Test
    fun `lastDeliveredAt is set only for DELIVERED events and takes max createdAt`() {
        val baseEvent = buildOrderItemEvent().copy(
            state = OrderItem.State.SHIPPED,
            version = 1L,
        )
        eventBus.simulatePublish(baseEvent)

        // Verify non-delivered event does not set lastDeliveredAt
        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            with(dbRetailerPurchasedProducts.single()) {
                assertThat(lastDeliveredAt).isNull()
                assertThat(lastOrderedAt).isEqualTo(baseEvent.createdAt)
            }
        }

        // Send a DELIVERED event
        clock.advance(2, TimeUnit.HOURS)
        val deliveryTime = clock.currentDateTime()
        val deliveredEvent = baseEvent.copy(
            state = OrderItem.State.DELIVERED,
            createdAt = deliveryTime,
            updatedAt = deliveryTime,
            version = 2L,
        )
        eventBus.simulatePublish(deliveredEvent)

        // Verify lastDeliveredAt is now set
        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            with(dbRetailerPurchasedProducts.single()) {
                assertThat(lastDeliveredAt).isEqualTo(deliveryTime)
                assertThat(lastOrderedAt).isEqualTo(deliveryTime)
            }
        }

        // Send another DELIVERED event with earlier createdAt - should not update lastDeliveredAt
        val earlierDeliveryTime = deliveryTime.minusHours(1)
        val earlierDeliveredEvent = baseEvent.copy(
            state = OrderItem.State.DELIVERED,
            createdAt = earlierDeliveryTime,
            updatedAt = earlierDeliveryTime,
            version = 3L,
        )
        eventBus.simulatePublish(earlierDeliveredEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            assertThat(dbRetailerPurchasedProducts.single().lastDeliveredAt).isEqualTo(deliveryTime) // Should still be the later time
        }

        // Send another DELIVERED event with later createdAt - should update lastDeliveredAt
        clock.advance(1, TimeUnit.HOURS)
        val laterDeliveryTime = clock.currentDateTime()
        val laterDeliveredEvent = baseEvent.copy(
            state = OrderItem.State.DELIVERED,
            createdAt = laterDeliveryTime,
            updatedAt = laterDeliveryTime,
            version = 4L,
        )
        eventBus.simulatePublish(laterDeliveredEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            assertThat(dbRetailerPurchasedProducts.single().lastDeliveredAt).isEqualTo(laterDeliveryTime)
        }

        // Send a non-DELIVERED event and verify lastDeliveredAt doesn't change
        clock.advance(2, TimeUnit.HOURS)
        val nonDeliveredEvent = baseEvent.copy(
            state = OrderItem.State.SHIPPED,
            updatedAt = clock.currentDateTime(),
            version = 5L,
        )
        eventBus.simulatePublish(nonDeliveredEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            assertThat(dbRetailerPurchasedProducts.single().lastDeliveredAt).isEqualTo(laterDeliveryTime) // Should not change
        }
    }

    @Test
    fun `lastOrderedAt takes max createdAt from events regardless of version`() {
        val baseEvent = buildOrderItemEvent().copy(version = 5L)
        eventBus.simulatePublish(baseEvent)

        clock.advance(10, TimeUnit.HOURS)
        val laterTime = clock.currentDateTime()
        eventBus.simulatePublish(
            baseEvent.copy(
                token = Token.generate<ORDER_ITEM>(),
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                createdAt = laterTime,
                updatedAt = laterTime,
                state = OrderItem.State.DELIVERED,
                version = 2L,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val retailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            assertThat(retailerPurchasedProducts.single().lastOrderedAt).isEqualTo(laterTime)
        }

        val earlierTime = laterTime.minusHours(1)
        eventBus.simulatePublish(
            baseEvent.copy(
                token = Token.generate<ORDER_ITEM>(),
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                createdAt = earlierTime,
                updatedAt = earlierTime,
                version = 6L,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerPurchasedProducts = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
                addEq(row.cid.retailerToken, baseEvent.retailerToken!!)
            }.set()

            assertThat(dbRetailerPurchasedProducts.single().lastOrderedAt).isEqualTo(laterTime)
        }
    }

    private fun buildOrderItemEvent(): OrderItemEvent {
        return OrderItemEvent(
            token = Token.generate(),
            type = OrderItem.Type.PRODUCT,
            retailerToken = Token.generate(),
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            brandToken = Token.generate(),
            quantity = 5,
            state = OrderItem.State.DELIVERED,
            version = 5L,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            brandPriceMinor = 15,
            brandCurrency = "USD",
            brandOrderToken = Token.generate(),
            productCollectionToken = null,
        )
    }
}
