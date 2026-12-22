package com.faire.carts.nudges

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.producers.ShipmentLabelFormatter
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val MINIMUM_CENTS = 200_00L

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class NudgeShipmentResolverTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val resolver = NudgeShipmentResolver(ShipmentLabelFormatter(FakeEnglishStringTranslator()))

    @Test
    fun `features the earliest shipment above minimum and counts only shipments above minimum`() {
        val inStockItem = CartItemFixture.create()
        val preorderItem = preorderItem()
        val cartItems = listOf(inStockItem, preorderItem)

        val result = resolver.resolve(
            brandStats = brandStatsWithShipments(mapOf(inStockItem to 120_00L, preorderItem to 250_00L)),
            brandCartItems = cartItems,
            visitCartItemToken = null,
        )

        assertThat(result).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(250_00L, USD),
                amountBelowMinimum = moneyOf(-50_00L, USD),
                checkoutTotal = moneyOf(250_00L, USD),
                cartItems = listOf(preorderItem),
                label = "Shipment 2 of 2",
            ),
        )
    }

    @Test
    fun `features the earliest shipment and counts every item when every shipment is under minimum`() {
        val inStockItem = CartItemFixture.create()
        val preorderItem = preorderItem()
        val cartItems = listOf(inStockItem, preorderItem)

        val result = resolver.resolve(
            brandStats = brandStatsWithShipments(mapOf(inStockItem to 120_00L, preorderItem to 50_00L)),
            brandCartItems = cartItems,
            visitCartItemToken = null,
        )

        assertThat(result).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(120_00L, USD),
                amountBelowMinimum = moneyOf(80_00L, USD),
                checkoutTotal = moneyOf(170_00L, USD),
                cartItems = listOf(inStockItem),
                label = "Shipment 1 of 2",
            ),
        )
    }

    @Test
    fun `features the in-stock shipment and counts every item when every shipment is above minimum`() {
        val inStockItem = CartItemFixture.create()
        val preorderItem = preorderItem()
        val cartItems = listOf(inStockItem, preorderItem)

        val result = resolver.resolve(
            brandStats = brandStatsWithShipments(mapOf(inStockItem to 300_00L, preorderItem to 200_00L)),
            brandCartItems = cartItems,
            visitCartItemToken = null,
        )

        assertThat(result).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(300_00L, USD),
                amountBelowMinimum = moneyOf(-100_00L, USD),
                checkoutTotal = moneyOf(500_00L, USD),
                cartItems = listOf(inStockItem),
                label = "Shipment 1 of 2",
            ),
        )
    }

    @Test
    fun `features the shipment remembered for the visit over the one above minimum`() {
        val inStockItem = CartItemFixture.create()
        val preorderItem = preorderItem()
        val cartItems = listOf(inStockItem, preorderItem)

        val result = resolver.resolve(
            brandStats = brandStatsWithShipments(mapOf(inStockItem to 120_00L, preorderItem to 250_00L)),
            brandCartItems = cartItems,
            visitCartItemToken = inStockItem.token!!.toToken(),
        )

        assertThat(result).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(120_00L, USD),
                amountBelowMinimum = moneyOf(80_00L, USD),
                checkoutTotal = moneyOf(250_00L, USD),
                cartItems = listOf(inStockItem),
                label = "Shipment 1 of 2",
            ),
        )
    }

    @Test
    fun `leaves the label unset when the brand cart has one shipment`() {
        val inStockItem = CartItemFixture.create()

        val result = resolver.resolve(
            brandStats = brandStatsWithShipments(mapOf(inStockItem to 250_00L)),
            brandCartItems = listOf(inStockItem),
            visitCartItemToken = null,
        )

        assertThat(result.cartItems).containsExactly(inStockItem)
        assertThat(result.label).isNull()
    }

    @Test
    fun `describes the whole brand cart when the brand has no shipments`() {
        val cartItems = listOf(CartItemFixture.create(), preorderItem())
        val brandStats = BrandStatsFixture.create(
            itemTotal = moneyOf(170_00L, USD),
            amountBelowMinimum = moneyOf(30_00L, USD),
        )

        val result = resolver.resolve(brandStats = brandStats, brandCartItems = cartItems, visitCartItemToken = null)

        assertThat(result).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(170_00L, USD),
                amountBelowMinimum = moneyOf(30_00L, USD),
                checkoutTotal = moneyOf(170_00L, USD),
                cartItems = cartItems,
                label = null,
            ),
        )
    }

    private fun preorderItem(): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        )
    }

    private fun brandStatsWithShipments(subtotalCentsByCartItem: Map<CartItem, Long>): BrandStats {
        return BrandStatsFixture.create(
            itemTotal = moneyOf(subtotalCentsByCartItem.values.sum(), USD),
            minimumAmount = moneyOf(MINIMUM_CENTS, USD),
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = subtotalCentsByCartItem.keys.toList(),
                itemPrices = subtotalCentsByCartItem.entries.associate { (cartItem, cents) ->
                    cartItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                        originalTotalItemPrice = moneyOf(cents, USD),
                        discountedTotalItemPrice = moneyOf(cents, USD),
                    )
                },
                minimumAmount = moneyOf(MINIMUM_CENTS, USD),
                currency = USD,
            ),
        )
    }
}
