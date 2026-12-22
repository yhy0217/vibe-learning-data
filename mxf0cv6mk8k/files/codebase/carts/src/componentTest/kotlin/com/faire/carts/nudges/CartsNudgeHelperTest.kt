package com.faire.carts.nudges

import com.faire.brand.BrandMinimums
import com.faire.brand.FakeBrandMinimums
import com.faire.brand.minimums.FakePreorderMinimumGroupingProvider
import com.faire.brand.minimums.PreorderMinimumGroupingProvider
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.BrandCartFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.VisitFeaturedCartItemCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.core.time.TestClock
import com.faire.dates.BusinessDaysCalculator
import com.faire.dates.NoopBusinessDaysDataLoader
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.CartItem
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VISIT_ID = "visit-1"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartsNudgeHelperTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(FakeCaffeineProviderModule())
            install(DefaultSettingsModule())
            install(TestSessionDataProviderModule())
            bind<BrandMinimums>().toInstance(FakeBrandMinimums())
            bind<PreorderMinimumGroupingProvider>().to<FakePreorderMinimumGroupingProvider>()
            bind<MoneyChanger>().toInstance(FakeMoneyChanger())
            bind<BusinessDaysCalculator.BusinessDaysDataLoader>().toInstance(NoopBusinessDaysDataLoader)
            bind<UserSessionCurrencyProvider>().toInstance(FakeUserSessionCurrencyProvider())
            bind<StringTranslator>().toInstance(FakeEnglishStringTranslator())
            bind<BrandProductPromoPriceCalculator.Factory>().toInstance(
                mockk {
                    every { createForProducts(any(), any()) } returns mockk {
                        every { calculateCartItemTotalPrices(cartItem = any(), targetCurrency = any()) } returns null
                    }
                },
            )
            bind<CartItemGroupKeyFactory>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var cartsNudgeHelper: CartsNudgeHelper

    @Inject
    private lateinit var visitFeaturedCartItemCache: VisitFeaturedCartItemCache

    @Inject
    private lateinit var preorderMinimumGroupingProvider: FakePreorderMinimumGroupingProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val retailer = CartRetailerFixture.create()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailer.token, visitId = VISIT_ID)

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, true)
        settingsMutator.writeSingleValue(ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103, true)
        preorderMinimumGroupingProvider.groupingByBrandToken[brandToken] = PER_SHIP_DATE
        sessionDataProvider.set(sessionData)
    }

    @Test
    fun `features the shipment remembered for the visit over the one above minimum`() {
        val inStockItem = CartItemFixture.create(
            brandToken = brandToken,
            quantity = 4L,
            price = moneyOf(30_00L, USD),
            includesTester = false,
        )
        val preorderItem = CartItemFixture.create(
            brandToken = brandToken,
            quantity = 10L,
            price = moneyOf(25_00L, USD),
            includesTester = false,
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        )
        val cartData = cartData(listOf(inStockItem, preorderItem))
        val brandCartToken = cartData.brandCarts.single().token!!.toToken<BRAND_CART>()
        visitFeaturedCartItemCache.set(
            sessionData = sessionData,
            cartItemTokenByBrandCart = mapOf(brandCartToken to inStockItem.token!!.toToken()),
        )

        val result = cartsNudgeHelper.getCartNudgeInfo(
            retailer = retailer,
            brandToken = brandToken,
            cartData = cartData,
            sessionData = sessionData,
        )

        assertThat(result?.shipment).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(120_00L, USD),
                amountBelowMinimum = moneyOf(80_00L, USD),
                checkoutTotal = moneyOf(250_00L, USD),
                cartItems = listOf(inStockItem),
                label = "Shipment 1 of 2",
            ),
        )
    }

    private fun cartData(cartItems: List<CartItem>): CartDataWithCartProduct {
        return CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = cartItems,
            brandCarts = listOf(BrandCartFixture.create(brandToken = brandToken, items = cartItems)),
            brands = mapOf(brandToken to CartBrandFixture.create(token = brandToken)),
            products = cartItems.associate { cartItem ->
                val productToken = cartItem.productToken!!.toToken<PRODUCT>()
                productToken to CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)
            },
            productOptions = cartItems.associate { cartItem ->
                val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    brandToken = brandToken,
                )
            },
        )
    }
}
