package com.faire.carts.producers

import com.faire.carts.CartItemFixture
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.PreorderShipmentConsolidation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.CartItem
import com.faire.settings.DefaultSettingsModule
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.net.URLDecoder
import kotlin.text.Charsets.UTF_8

private val OCT_30 = DateTime(2026, 10, 30, 12, 0, DateTimeZone.UTC)
private val NOV_2 = DateTime(2026, 11, 2, 12, 0, DateTimeZone.UTC)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ShipmentShopMoreFactoryTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CartsLocalizationModule)
            install(FakeAmazonDynamoDbModule())
            install(CartsDateFormatterModule)
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(ActionScopedLocaleKeyModule())
            install(StringTranslatorModule)
            install(FakeCaffeineProviderModule())
            install(FaireExecutorsModule())
            install(NoOpMetricsModule)
            install(FakeMysqlModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(NoopEventPublisherModule)
            install(TestClockModule())
            install(ActionScopedHttpServletRequestModule)
            install(ActionScopedRequestInformationModule)
        }
    }

    @Inject
    private lateinit var shipmentShopMoreFactory: ShipmentShopMoreFactory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `an in-stock shipment links to the products that ship ASAP`() {
        val item = CartItemFixture.create(brandToken = brandToken)

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipmentOf(item), listOf(item))

        assertThat(shopMore?.decoded()).isEqualTo(
            ShipmentShopMore(
                label = "Shop more items that ship ASAP",
                url = "/brand/${brandToken.id}?filters=ship_date:now&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            ),
        )
    }

    @Test
    fun `a preorder shipment links to the products that ship on its date`() {
        val item = preorderItem(OCT_30)

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipmentOf(item), listOf(item))

        assertThat(shopMore?.decoded()).isEqualTo(
            ShipmentShopMore(
                label = "Shop more items that ship Oct 30",
                url = "/brand/${brandToken.id}?filters=ship_date:2026-10-30&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            ),
        )
    }

    @Test
    fun `a preorder shipment with several ship dates filters on each date and links to items for this shipment`() {
        val laterItem = preorderItem(NOV_2)
        val earlierItem = preorderItem(OCT_30)
        val sameDayItem = preorderItem(OCT_30.plusHours(3))

        val shopMore = shipmentShopMoreFactory.create(
            brandToken = brandToken,
            shipment = shipmentOf(earlierItem),
            items = listOf(laterItem, earlierItem, sameDayItem),
        )

        assertThat(shopMore?.label).isEqualTo("Shop more items for this shipment")
        assertThat(shopMore?.decoded()?.url).isEqualTo(
            "/brand/${brandToken.id}?filters=ship_date:2026-10-30,ship_date:2026-11-02&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
        )
    }

    @Test
    fun `a preorder shipment whose items share a ship date keeps that date in its label`() {
        val item = preorderItem(OCT_30)
        val sameDayItem = preorderItem(OCT_30.plusHours(3))

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipmentOf(item), listOf(item, sameDayItem))

        assertThat(shopMore?.label).isEqualTo("Shop more items that ship Oct 30")
    }

    @Test
    fun `an in-stock shipment with a merged preorder links to items for this shipment`() {
        val inStockItem = CartItemFixture.create(brandToken = brandToken)
        val mergedPreorderItem = preorderItem(OCT_30)

        val items = listOf(inStockItem, mergedPreorderItem)

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipmentOf(items, MergeIntoInStock), items)

        assertThat(shopMore?.decoded()).isEqualTo(
            ShipmentShopMore(
                label = "Shop more items for this shipment",
                url = "/brand/${brandToken.id}?filters=ship_date:now,ship_date:2026-10-30&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            ),
        )
    }

    @Test
    fun `a started preorder is labeled with today but filters on its start date`() {
        val item = preorderItem(OCT_30)
        val shipment = shipmentOf(item)
        clock.setNow(NOV_2)

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipment, listOf(item))

        assertThat(shopMore?.decoded()).isEqualTo(
            ShipmentShopMore(
                label = "Shop more items that ship Nov 2",
                url = "/brand/${brandToken.id}?filters=ship_date:2026-10-30&refType=CART_SHIPMENT_SHOP_MORE&refCart=1",
            ),
        )
    }

    @Test
    fun `the ship date is the UTC day the window starts`() {
        val item = preorderItem(DateTime(2026, 10, 30, 22, 0, DateTimeZone.forID("America/Los_Angeles")))

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipmentOf(item), listOf(item))

        assertThat(shopMore?.decoded()?.url).contains("filters=ship_date:2026-10-31&")
    }

    @Test
    fun `a preorder shipment with no ship date on its items or its window has no shop-more link`() {
        val item = CartItemFixture.create(brandToken = brandToken, preordered = true)
        val shipment = shipmentOf(item)

        val shopMore = shipmentShopMoreFactory.create(brandToken, shipment, listOf(item))

        assertThat(shipment.isPreorder).isTrue()
        assertThat(shipment.shippingWindow).isNull()
        assertThat(shopMore).isNull()
    }

    private fun shipmentOf(item: CartItem): BrandCartShipment = shipmentOf(listOf(item), preorderConsolidation = null)

    private fun shipmentOf(items: List<CartItem>, preorderConsolidation: PreorderShipmentConsolidation?): BrandCartShipment {
        return brandCartShipmentsCalculator.calculate(
            cartItems = items,
            itemPrices = items.associate { item ->
                item.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                    originalTotalItemPrice = moneyOf(100_00L, USD),
                    discountedTotalItemPrice = moneyOf(100_00L, USD),
                )
            },
            minimumAmount = moneyOf(200_00L, USD),
            currency = USD,
            preorderConsolidation = preorderConsolidation,
        ).shipments.single()
    }

    private fun preorderItem(shipDate: DateTime): CartItem {
        return CartItemFixture.create(
            brandToken = brandToken,
            preordered = true,
            expectedShipDate = shipDate.millis,
            expectedShipWindowDays = 14,
        )
    }

    private fun ShipmentShopMore.decoded() = copy(url = URLDecoder.decode(url, UTF_8))
}

private object MergeIntoInStock : PreorderShipmentConsolidation {
    override fun mergesIntoInStock(preorderShipDate: LocalDate?): Boolean = true

    override fun <T> clusterByShipDate(shipments: List<T>, shipDateOf: (T) -> LocalDate?): List<List<T>> =
        shipments.map { listOf(it) }
}
