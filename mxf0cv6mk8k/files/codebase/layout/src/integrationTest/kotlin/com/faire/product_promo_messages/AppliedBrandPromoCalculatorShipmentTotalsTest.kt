package com.faire.product_promo_messages

import com.faire.carts.CoreCartSetting.ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.Retailer
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.Optional

private const val BRAND_MINIMUM_CENTS = 100_00L
private const val ITEM_PRICE_CENTS = 150_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class AppliedBrandPromoCalculatorShipmentTotalsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var calculator: AppliedBrandPromoCalculator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `shipment totals treat expired preorder options as in-stock and upcoming ones as preorder`() {
        settingsMutator.writeSingleValue(ENABLE_SEPARATE_ORDER_MINIMUMS_RETAILER_261027, true)
        val now = clock.currentDateTime()
        val retailerToken = Token.generate<RETAILER>()
        val brandEvent = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = BRAND_MINIMUM_CENTS,
            reorderMinimumAmountCents = 50_00L,
        )
        testSetupHelper.setBrandMinimumPreferences(brandEvent.token, PER_SHIP_DATE)

        val inStockProduct = testSetupHelper.createProductForBrand(
            brandToken = brandEvent.token,
            createProductOption = false,
            preorderable = false,
        )
        val upcomingProduct = testSetupHelper.createProductForBrand(
            brandToken = brandEvent.token,
            createProductOption = false,
            preorderable = true,
        )
        val expiredProduct = testSetupHelper.createProductForBrand(
            brandToken = brandEvent.token,
            createProductOption = false,
            preorderable = true,
        )
        val inStockOption = testSetupHelper.createProductOption(
            productToken = inStockProduct.token,
            brandToken = brandEvent.token,
            optionName = "in-stock",
            orderabilityType = IMMEDIATE,
        )
        val upcomingOption = testSetupHelper.createProductOption(
            productToken = upcomingProduct.token,
            brandToken = brandEvent.token,
            optionName = "upcoming-preorder",
            orderabilityType = PREORDER,
            expectedShipDate = now.plusDays(30),
            expectedShipWindowDays = 14,
        )
        val expiredOption = testSetupHelper.createProductOption(
            productToken = expiredProduct.token,
            brandToken = brandEvent.token,
            optionName = "expired-preorder",
            orderabilityType = PREORDER,
            expectedShipDate = now.minusDays(21),
            expectedShipWindowDays = 7,
        )

        val cartItems = listOf(
            promoDetail(inStockProduct.token, inStockOption.token),
            promoDetail(upcomingProduct.token, upcomingOption.token),
            promoDetail(expiredProduct.token, expiredOption.token),
        )
        val retailer = Retailer(token = retailerToken.id, country = "USA", currency = USD.code)
        val brand = Brand(
            token = brandEvent.token.id,
            name = brandEvent.name,
            firstOrderMinimumAmountCents = BRAND_MINIMUM_CENTS,
            reorderMinimumAmountCents = 50_00L,
            minimums = brandEvent.minimums ?: listOf(),
        )
        val productsByToken = mapOf(
            inStockProduct.token to LayoutProduct(token = inStockProduct.token.id, preorderable = false),
            upcomingProduct.token to LayoutProduct(token = upcomingProduct.token.id, preorderable = true),
            expiredProduct.token to LayoutProduct(token = expiredProduct.token.id, preorderable = true),
        )

        val totals = withRetailerSession(retailerToken) {
            calculator.calculateBrandCartTotals(
                retailer = retailer,
                brand = brand,
                cartItems = cartItems,
                productsByToken = productsByToken,
                currency = USD,
            )
        }

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(ITEM_PRICE_CENTS * 3, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(ITEM_PRICE_CENTS * 2, USD))
    }

    private fun promoDetail(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): CartItemPromoDetail = CartItemPromoDetail(
        cartItemToken = Token.generate<CART_ITEM>(),
        productToken = productToken,
        productOptionToken = productOptionToken,
        quantity = 1L,
        priceCents = ITEM_PRICE_CENTS,
        currency = USD,
        testerPriceCents = 0L,
        testerPriceCurrency = USD,
        includesTester = false,
    )

    private fun <T> withRetailerSession(retailerToken: Token<RETAILER>, block: () -> T): T {
        val sessionData = sessionDataProvider.setRetailerUser(retailerToken = retailerToken)
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.of(sessionData))),
            block = block,
        )
    }
}
