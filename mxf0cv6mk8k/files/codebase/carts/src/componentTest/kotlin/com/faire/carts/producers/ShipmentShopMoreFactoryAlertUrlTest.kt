package com.faire.carts.producers

import com.faire.carts.CartItemFixture
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.CartItemPriceInfo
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val OCT_30 = DateTime(2026, 10, 30, 12, 0, DateTimeZone.UTC)
private val NOV_2 = DateTime(2026, 11, 2, 12, 0, DateTimeZone.UTC)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ShipmentShopMoreFactoryAlertUrlTest {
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
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `should filter an in-stock shipment's brand page to items that ship now`() {
        val item = CartItemFixture.create(brandToken = brandToken)

        val url = shipmentShopMoreFactory.alertBrandPageUrl(brandToken, shipmentOf(item), listOf(item))

        assertThat(url!!.decoded()).isEqualTo("/brand/${brandToken.id}?filters=ship_date:now")
    }

    @Test
    fun `should filter a preorder shipment's brand page to each of its items' ship dates`() {
        val laterItem = preorderItem(NOV_2)
        val earlierItem = preorderItem(OCT_30)

        val url = shipmentShopMoreFactory.alertBrandPageUrl(
            brandToken = brandToken,
            shipment = shipmentOf(earlierItem),
            items = listOf(laterItem, earlierItem),
        )

        assertThat(url!!.decoded()).isEqualTo("/brand/${brandToken.id}?filters=ship_date:2026-10-30,ship_date:2026-11-02")
    }

    @Test
    fun `should return null when a preorder shipment has no ship date`() {
        val item = CartItemFixture.create(brandToken = brandToken, preordered = true)

        val url = shipmentShopMoreFactory.alertBrandPageUrl(brandToken, shipmentOf(item), listOf(item))

        assertThat(url).isNull()
    }

    @Test
    fun `should never add a referrer to the link`() {
        val inStockItem = CartItemFixture.create(brandToken = brandToken)
        val preorderItem = preorderItem(OCT_30)

        val urls = listOf(
            shipmentShopMoreFactory.alertBrandPageUrl(brandToken, shipmentOf(inStockItem), listOf(inStockItem)),
            shipmentShopMoreFactory.alertBrandPageUrl(brandToken, shipmentOf(preorderItem), listOf(preorderItem)),
        )

        assertThat(urls).allSatisfy { url ->
            assertThat(url!!.asHttpUrl().queryParameterNames).containsExactly("filters")
        }
    }

    private fun shipmentOf(item: CartItem): BrandCartShipment {
        return brandCartShipmentsCalculator.calculate(
            cartItems = listOf(item),
            itemPrices = mapOf(
                item.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                    originalTotalItemPrice = moneyOf(100_00L, USD),
                    discountedTotalItemPrice = moneyOf(100_00L, USD),
                ),
            ),
            minimumAmount = moneyOf(200_00L, USD),
            currency = USD,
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

    private fun String.asHttpUrl(): HttpUrl = "https://www.faire.com".toHttpUrl().resolve(this)!!

    private fun String.decoded(): String = asHttpUrl().let { "${it.encodedPath}?${it.query}" }
}
