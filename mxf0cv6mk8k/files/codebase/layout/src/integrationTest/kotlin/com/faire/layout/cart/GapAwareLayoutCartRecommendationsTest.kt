package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GapAwareLayoutCartRecommendationsTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var gapAwareLayoutCartRecommendations: GapAwareLayoutCartRecommendations
    @Inject private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var cartToken: Token<CART>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        cartToken = Token.generate()
        brandToken = Token.generate()
        retailerToken = Token.generate()
    }

    @Test
    fun `reorders below-minimum carts to surface better gap closers`() {
        val fixture = givenGapRankingFixture(cartItemPriceCents = 10_00L)

        val ranked = gapAwareLayoutCartRecommendations.rankRpcProducts(
            rpcProducts = fixture.searchOrderTokens.map { RpcProductProto(token = it) },
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
        )

        assertThat(ranked.map { it.token })
            .containsExactly(fixture.betterGapCloserToken.id, fixture.weakerGapCloserToken.id)
    }

    @Test
    fun `preserves search order when the brand cart already meets minimum`() {
        val fixture = givenGapRankingFixture(cartItemPriceCents = 100_00L)

        val ranked = gapAwareLayoutCartRecommendations.rankRpcProducts(
            rpcProducts = fixture.searchOrderTokens.map { RpcProductProto(token = it) },
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
        )

        assertThat(ranked.map { it.token }).containsExactlyElementsOf(fixture.searchOrderTokens)
    }

    @Test
    fun `preserves search order when ranking input is empty`() {
        val ranked = gapAwareLayoutCartRecommendations.rankRpcProducts(
            rpcProducts = listOf(),
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
        )

        assertThat(ranked).isEmpty()
    }

    private fun givenGapRankingFixture(
        cartItemPriceCents: Long = 10_00L,
    ): GapRankingFixture {
        testSetupHelper.createBrand(
            token = brandToken,
            firstOrderMinimumAmountCents = 100_00L,
        )
        testSetupHelper.createRetailer(
            token = retailerToken,
            cartToken = cartToken,
        )

        val anchorProduct = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val weakerGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = weakerGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 20_00L,
        )
        val betterGapCloser = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            productToken = Token.generate(),
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = betterGapCloser.token,
            brandToken = brandToken,
            usdOptionWholesalePriceCents = 50_00L,
        )

        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = anchorProduct.token,
            price = moneyOf(cartItemPriceCents, USD),
        )

        return GapRankingFixture(
            weakerGapCloserToken = weakerGapCloser.token,
            betterGapCloserToken = betterGapCloser.token,
            searchOrderTokens = listOf(weakerGapCloser.token.id, betterGapCloser.token.id),
        )
    }

    private data class GapRankingFixture(
        val weakerGapCloserToken: Token<PRODUCT>,
        val betterGapCloserToken: Token<PRODUCT>,
        val searchOrderTokens: List<String>,
    )
}
