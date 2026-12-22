package com.faire.carts.producers

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandStatsResolverTest {
    private val brandMinimumsRetailer = BrandMinimumsRetailer(
        token = Token.generate<RETAILER>(),
        orderMinimumOverrides = listOf(),
        country = Country.USA,
        state = LegacyStateOrProvince.CA,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val cartBrandStatsCalculator = mockk<CartBrandStatsCalculator>()
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader> {
        every { load(any()) } answers { firstArg<Collection<Token<BRAND>>>().associateWith { WITH_ATS_ORDERS } }
    }
    private val resolver = CartSummaryBrandStatsResolver(cartBrandStatsCalculator, preorderMinimumGroupingLoader)

    @Test
    fun `computes stats with no blocked brands or restrictions and passes the FBF minimum check through`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = BrandCartFixture.create(brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val minimumsByBrand = mapOf(brandToken to moneyOf(100_00L, USD))
        val brandStats = BrandStatsFixture.create(brandToken = brandToken)
        every { preorderMinimumGroupingLoader.load(listOf(brandToken)) } returns mapOf(brandToken to PER_SHIP_DATE)

        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand.toBrandStatsBrand(preorderMinimumGrouping = PER_SHIP_DATE),
                brandCart = brandCart,
                productPromoPriceCalculator = null,
                currency = USD,
                minimumAmountByBrandToken = minimumsByBrand,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
                isFbfBenefitBrandsAboveMinimum = true,
            )
        } returns brandStats

        val result = resolver.resolve(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandProductPromoPriceCalculator = null,
            brandMinimumsRetailer = brandMinimumsRetailer,
            currencyUnit = USD,
            minimumAmountByBrandToken = minimumsByBrand,
            isFbfBenefitBrandsAboveMinimum = true,
        )

        assertThat(result).isEqualTo(mapOf(brandToken to brandStats))
    }

    @Test
    fun `skips brand carts whose brand was not loaded`() {
        val result = resolver.resolve(
            brandCarts = listOf(BrandCartFixture.create(brandToken = Token.generate<BRAND>())),
            cartBrands = mapOf(),
            brandProductPromoPriceCalculator = null,
            brandMinimumsRetailer = brandMinimumsRetailer,
            currencyUnit = USD,
            minimumAmountByBrandToken = mapOf(),
            isFbfBenefitBrandsAboveMinimum = false,
        )

        assertThat(result).isEmpty()
    }
}
