package com.faire.carts.totals

import com.faire.carts.persistence.CartItemForCartTotals
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.test.asserts.containsExactly
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartTotalsCalculatorComponentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestMoneyChangerModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
        }
    }

    @Inject
    private lateinit var calculator: CartTotalsCalculator

    @Test
    fun `computeCartTotal sums line totals and per-brand convertCartItemTotalPrice`() {
        val b1 = Token.generate<BRAND>()
        val b2 = Token.generate<BRAND>()
        val cartItemPricingRows = listOf(
            CartItemForCartTotals(
                cartItemToken = Token.generate<CART_ITEM>(),
                brandToken = b1,
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                productCollectionToken = null,
                priceCents = 100_00L,
                currency = USD,
                quantity = 2,
                includesTester = false,
                testerPriceCents = null,
            ),
            CartItemForCartTotals(
                cartItemToken = Token.generate<CART_ITEM>(),
                brandToken = b2,
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                productCollectionToken = null,
                priceCents = 10_00L,
                currency = USD,
                quantity = 3,
                includesTester = false,
                testerPriceCents = null,
            ),
        )
        val brandShops = mapOf(b1 to USD, b2 to USD)

        val result = calculator.computeCartTotal(
            cartItemPricingRows = cartItemPricingRows,
            brandTokenToShopCurrency = brandShops,
            requestCurrency = USD,
            retailerCurrency = USD,
            useBrandCurrencies = false,
        )

        assertThat(result.amount).isEqualToUSD(2 * 100_00L + 3 * 10_00L)
        assertThat(result.maxItemAmount).isEqualToUSD(100_00L)
        assertThat(result.totalsByBrand).containsExactly(
            b1.id to moneyOf(200_00L, USD),
            b2.id to moneyOf(30_00L, USD),
        )
    }

    @Test
    fun `computeBrandCartAmounts groups by brand`() {
        val brand = Token.generate<BRAND>()
        val cartItemPricingRows = listOf(
            CartItemForCartTotals(
                cartItemToken = Token.generate<CART_ITEM>(),
                brandToken = brand,
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                productCollectionToken = null,
                priceCents = 5_00L,
                currency = USD,
                quantity = 4,
                includesTester = false,
                testerPriceCents = null,
            ),
        )
        val brandCartAmountByBrand = calculator.computeBrandCartAmounts(
            cartItemPricingRows = cartItemPricingRows,
            brandTokenToShopCurrency = mapOf(brand to USD),
            requestCurrency = USD,
            retailerCurrency = USD,
            useBrandCurrencies = false,
        )

        assertThat(brandCartAmountByBrand).containsExactly(
            brand.id to GetBrandCartAmountsResponse.BrandCartAmounts(
                amount = moneyOf(20_00L, USD),
                maxItemAmount = moneyOf(5_00L, USD),
            ),
        )
    }
}
