package com.faire.shipments

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.producers.ResolvedRetailerShipToAddress
import com.faire.carts.v2.BrandCartShipments
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.combine
import com.faire.core.time.TestClock
import com.faire.money.FakeMoneyChanger
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItem
import com.faire.settings.Settings
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.producers.GuaranteedShippingCostsEstimateRequestProducer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class GuaranteedShippingCostsEstimateRequestProducerTest {
    private val now = DateTime(2026, 11, 10, 0, 0, UTC)
    private val settings = mockk<Settings>()
    private val producer = GuaranteedShippingCostsEstimateRequestProducer(TestClock(now), FakeMoneyChanger(), settings)

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val brandCartShipments = mockk<BrandCartShipments>(relaxed = true)
    private val start = DateTime(2026, 11, 15, 0, 0, UTC)
    private val shortWindow = ShippingWindow(start, 15)
    private val longWindow = ShippingWindow(start, 29)

    @Test
    fun `combines windows only for brands with BrandCartShipments when the toggle is on`() {
        val request = produceRequest(TestItem(shortWindow), TestItem(longWindow))

        assertThat(request.productOptionsInfoByBrandShippingWindow.keys).containsExactly(
            BrandAndShippingWindow(brandToken, listOf(shortWindow, longWindow).combine()),
        )
    }

    @Test
    fun `keeps per-item windows when BrandCartShipments is null even if the toggle is on`() {
        val request = produceRequest(TestItem(shortWindow), TestItem(longWindow), shipments = null)

        assertThat(request.productOptionsInfoByBrandShippingWindow.keys).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, shortWindow),
            BrandAndShippingWindow(brandToken, longWindow),
        )
    }

    @Test
    fun `keeps per-item windows when the toggle is off even with BrandCartShipments`() {
        val request = produceRequest(TestItem(shortWindow), TestItem(longWindow), toggleEnabled = false)

        assertThat(request.productOptionsInfoByBrandShippingWindow.keys).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, shortWindow),
            BrandAndShippingWindow(brandToken, longWindow),
        )
    }

    @Test
    fun `zero-quantity preorders do not widen the combined shipment window`() {
        val request = produceRequest(TestItem(shortWindow), TestItem(longWindow, quantity = 0))

        assertThat(request.productOptionsInfoByBrandShippingWindow.keys).containsExactly(
            BrandAndShippingWindow(brandToken, shortWindow),
        )
        assertThat(request.productOptionsInfoByBrandShippingWindow.values.single()).hasSize(1)
    }

    @Test
    fun `uses CartItem preordered instead of a future expected ship date alone`() {
        val requestedShipDate = DateTime(2026, 12, 1, 0, 0, UTC).millis
        val request = produceRequest(
            TestItem(shortWindow, preordered = false),
            requestedShipDates = mapOf(brandToken.id to requestedShipDate),
        )

        assertThat(request.productOptionsInfoByBrandShippingWindow.keys).containsExactly(
            BrandAndShippingWindow(brandToken, ShippingWindow.from(requestedShipDate, 0)),
        )
    }

    private fun produceRequest(
        vararg items: TestItem,
        toggleEnabled: Boolean = true,
        shipments: BrandCartShipments? = brandCartShipments,
        requestedShipDates: Map<String, Long> = mapOf(),
    ): ShippingCostEstimateRequest {
        every {
            settings.get(any<Token<RETAILER>>(), ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103)
        } returns toggleEnabled
        val itemsByToken = items.associateBy { Token.generate<CART_ITEM>() }

        return producer.produces(
            cartItemsV2 = itemsByToken.map { (token, item) -> cartItemV2(token, item) },
            cartItems = itemsByToken.map { (token, item) -> cartItem(token, item) },
            cartRetailer = CartRetailerFixture.create(),
            retailerShipToAddress = ResolvedRetailerShipToAddress(null),
            currencyUnit = USD,
            products = mapOf(
                productToken to CartProductForCartRetrievalFixture.create(
                    token = productToken,
                    brandToken = brandToken,
                    preorderable = true,
                ),
            ),
            supportsGuaranteedShipping = mapOf(brandToken to true),
            brands = mapOf(brandToken to CartBrandFixture.create(token = brandToken)),
            brandStatsByBrandToken = mapOf(
                brandToken to BrandStatsFixture.create(brandToken = brandToken, shipments = shipments),
            ),
            requestedShipDates = requestedShipDates,
        )
    }

    private fun cartItemV2(token: Token<CART_ITEM>, item: TestItem): CartItemV2 {
        return CartItemV2(
            token = token.id,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
            quantity = item.quantity,
            price = moneyOf(20_00L, USD),
            expectedShipDate = item.window.start.millis,
            expectedShipWindowDays = item.window.durationDays.toLong(),
            savedForLater = false,
        )
    }

    private fun cartItem(token: Token<CART_ITEM>, item: TestItem): CartItem {
        return CartItemFixture.create(
            token = token,
            brandToken = brandToken,
            productToken = productToken,
            quantity = item.quantity,
            preordered = item.preordered,
            expectedShipDate = item.window.start.millis,
            expectedShipWindowDays = item.window.durationDays.toLong(),
        )
    }

    private data class TestItem(
        val window: ShippingWindow,
        val preordered: Boolean = true,
        val quantity: Long = 1,
    )
}
