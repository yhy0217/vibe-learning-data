package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasRecentOrdersFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: ThematicIdeasRecentOrdersFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `returns only the newest 4 products per retailer without starving another retailer in the batch`() {
        val busyRetailer = testSetupHelper.createRetailer().token
        val quietRetailer = testSetupHelper.createRetailer().token
        val busyProducts = (1..6).map { hoursAgo ->
            createOrderItem(busyRetailer, OrderItem.State.SHIPPED, clock.currentDateTime().minusHours(hoursAgo))
        }
        val quietProduct = createOrderItem(
            quietRetailer,
            OrderItem.State.SHIPPED,
            clock.currentDateTime().minusDays(30),
        )

        val result = fetcher.fetch(setOf(busyRetailer, quietRetailer))

        assertThat(result.getValue(busyRetailer)).containsExactlyElementsOf(busyProducts.take(4).map { it.id })
        assertThat(result.getValue(quietRetailer)).containsExactly(quietProduct.id)
    }

    @Test
    fun `ranks pending-only and ordered-only products within 90 days by latest activity, breaking ties by token`() {
        val retailer = testSetupHelper.createRetailer().token
        val now = clock.currentDateTime()
        val pendingProduct = createOrderItem(retailer, OrderItem.State.WAITING_ON_ORDER, now.minusHours(1))
        val tiedProducts = listOf(
            createOrderItem(retailer, OrderItem.State.SHIPPED, now.minusHours(3)),
            createOrderItem(retailer, OrderItem.State.WAITING_ON_ORDER, now.minusHours(3)),
        )
        createOrderItem(retailer, OrderItem.State.WAITING_ON_ORDER, now.minusDays(91))
        createOrderItem(retailer, OrderItem.State.SHIPPED, now.minusDays(91))

        val result = fetcher.fetch(setOf(retailer))

        assertThat(result.getValue(retailer)).containsExactlyElementsOf(
            listOf(pendingProduct.id) + tiedProducts.map { it.id }.sorted(),
        )
    }

    private fun createOrderItem(
        retailerToken: Token<RETAILER>,
        state: OrderItem.State,
        createdAt: DateTime,
    ): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            brandToken = Token.generate<BRAND>(),
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = state,
            now = createdAt,
        )
        return productToken
    }
}
