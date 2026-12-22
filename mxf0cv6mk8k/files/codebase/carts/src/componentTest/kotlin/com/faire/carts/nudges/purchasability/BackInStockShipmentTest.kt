package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandStatsFixture
import com.faire.carts.BrandStatsWithShipmentsFixture
import com.faire.carts.CartItemFixture
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BackInStockShipmentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandStatsWithShipmentsFixture: BrandStatsWithShipmentsFixture

    @Test
    fun `should return null when the brand cart has no shipments`() {
        val item = CartItemFixture.create()

        assertThat(BrandStatsFixture.create().shipmentHolding(item.cartItemToken())).isNull()
    }

    @Test
    fun `should return null when the brand cart has one shipment`() {
        val item = CartItemFixture.create()
        val brandStats = brandStatsWithShipmentsFixture.create(mapOf(item to 100_00L))

        assertThat(brandStats.shipmentHolding(item.cartItemToken())).isNull()
    }

    @Test
    fun `should return null when no shipment holds the item`() {
        val brandStats = brandStatsWithShipmentsFixture.create(
            mapOf(CartItemFixture.create() to 100_00L, preorderItem(daysAhead = 30) to 100_00L),
        )

        assertThat(brandStats.shipmentHolding(Token.generate())).isNull()
    }

    @Test
    fun `should return the in-stock shipment as 1 of 2 for an in-stock item next to a preorder shipment`() {
        val inStockItem = CartItemFixture.create()
        val brandStats = brandStatsWithShipmentsFixture.create(
            mapOf(inStockItem to 100_00L, preorderItem(daysAhead = 30) to 100_00L),
        )

        val result = brandStats.shipmentHolding(inStockItem.cartItemToken())!!

        assertThat(result).isEqualTo(BackInStockShipment(shipment = brandStats.shipments!!.shipments[0], position = 1, count = 2))
        assertThat(result.shipment.isPreorder).isFalse()
        assertThat(result.shipment.cartItemTokens).containsExactly(inStockItem.cartItemToken())
    }

    @Test
    fun `should return the preorder shipment as 2 of 2 for a preordered item`() {
        val preorderItem = preorderItem(daysAhead = 30)
        val brandStats = brandStatsWithShipmentsFixture.create(
            mapOf(CartItemFixture.create() to 100_00L, preorderItem to 100_00L),
        )

        val result = brandStats.shipmentHolding(preorderItem.cartItemToken())!!

        assertThat(result).isEqualTo(BackInStockShipment(shipment = brandStats.shipments!!.shipments[1], position = 2, count = 2))
        assertThat(result.shipment.isPreorder).isTrue()
        assertThat(result.shipment.cartItemTokens).containsExactly(preorderItem.cartItemToken())
    }

    @Test
    fun `should return the shipment for the item's ship date when the brand cart has two preorder shipments`() {
        val earlierItem = preorderItem(daysAhead = 30)
        val laterItem = preorderItem(daysAhead = 60)
        val brandStats = brandStatsWithShipmentsFixture.create(mapOf(laterItem to 100_00L, earlierItem to 100_00L))

        val result = brandStats.shipmentHolding(laterItem.cartItemToken())!!

        assertThat(result).isEqualTo(BackInStockShipment(shipment = brandStats.shipments!!.shipments[1], position = 2, count = 2))
        assertThat(result.shipment.cartItemTokens).containsExactly(laterItem.cartItemToken())
    }

    private fun preorderItem(daysAhead: Int): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(daysAhead).millis,
            expectedShipWindowDays = 14,
        )
    }

    private fun CartItem.cartItemToken(): Token<CART_ITEM> = token!!.toToken()
}
