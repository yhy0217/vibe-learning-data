package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.proto.data.CartItemWithoutProductFields
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandStatsProducerTest {
    private val cartBrandStatsCalculator = mockk<CartBrandStatsCalculator>()
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader> {
        every { load(any()) } answers { firstArg<Collection<Token<BRAND>>>().associateWith { WITH_ATS_ORDERS } }
    }
    private val producer = CartSummaryBrandStatsProducer(
        CartSummaryBrandStatsResolver(cartBrandStatsCalculator, preorderMinimumGroupingLoader),
    )

    @Test
    fun `adds stats for brand carts whose items were all auto-removed, in brand cart order`() {
        val autoRemovedBrandToken = Token.generate<BRAND>()
        val positiveQuantityBrandToken = Token.generate<BRAND>()
        val emptyBrandToken = Token.generate<BRAND>()
        val brandTokens = listOf(autoRemovedBrandToken, positiveQuantityBrandToken, emptyBrandToken)
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = brandTokens)
        val autoRemovedBrandCart = paginatedBrandCartsData.brandCarts.first().brandCart!!.copy(items = listOf())
        val positiveQuantityBrandStats = BrandStatsFixture.create(brandToken = positiveQuantityBrandToken)
        val autoRemovedBrandStats = BrandStatsFixture.create(brandToken = autoRemovedBrandToken)
        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = any(),
                brand = any(),
                brandCart = autoRemovedBrandCart,
                productPromoPriceCalculator = any(),
                currency = any(),
                minimumAmountByBrandToken = any(),
                blockedBrands = any(),
                brandRestrictions = any(),
                isFbfBenefitBrandsAboveMinimum = any(),
            )
        } returns autoRemovedBrandStats

        val result = produce(
            paginatedBrandCartsData = paginatedBrandCartsData,
            positiveQuantityBrandStats = mapOf(positiveQuantityBrandToken to positiveQuantityBrandStats),
            autoRemovedCartItems = listOf(
                CartItemWithoutProductFieldsFixture.create(brandToken = autoRemovedBrandToken, quantity = 0L),
            ),
        )

        assertThat(result.keys).containsExactly(autoRemovedBrandToken, positiveQuantityBrandToken)
        assertThat(result.getValue(autoRemovedBrandToken)).isEqualTo(autoRemovedBrandStats)
        assertThat(result.getValue(positiveQuantityBrandToken)).isEqualTo(positiveQuantityBrandStats)
    }

    @Test
    fun `reuses the positive-quantity stats of a brand that also has auto-removed items`() {
        val brandToken = Token.generate<BRAND>()
        val positiveQuantityBrandStats = mapOf(brandToken to BrandStatsFixture.create(brandToken = brandToken))

        val result = produce(
            paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = listOf(brandToken)),
            positiveQuantityBrandStats = positiveQuantityBrandStats,
            autoRemovedCartItems = listOf(CartItemWithoutProductFieldsFixture.create(brandToken = brandToken, quantity = 0L)),
        )

        assertThat(result).isEqualTo(positiveQuantityBrandStats)
    }

    private fun produce(
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
        positiveQuantityBrandStats: Map<Token<BRAND>, BrandStats>,
        autoRemovedCartItems: List<CartItemWithoutProductFields>,
    ): Map<Token<BRAND>, BrandStats> = producer.produces(
        positiveQuantityBrandStats = positiveQuantityBrandStats,
        paginatedBrandCartsData = paginatedBrandCartsData,
        autoRemovedCartItems = autoRemovedCartItems,
        cartBrands = paginatedBrandCartsData.brandCarts.associate { brandCartData ->
            val brandToken = brandCartData.brandCart!!.brandToken!!.toToken<BRAND>()
            brandToken to CartBrandFixture.create(token = brandToken)
        },
        brandProductPromoPriceCalculator = null,
        brandMinimumsRetailer = null,
        currencyUnit = USD,
        minimumAmountByBrandToken = mapOf(),
        isFbfBenefitBrandsAboveMinimum = false,
    )
}
