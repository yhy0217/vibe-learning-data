package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.brands.proto.BrandPenaltyType
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClient
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewDownrankedBrandFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val FAILURE_MESSAGE = "brands service unavailable"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewDownrankedBrandFetcherTest {
    private val brandPenaltyClient = FakeBrandPenaltyRPCServiceClient(TestClock())
    private val fetcher = MsrpReviewDownrankedBrandFetcher(brandPenaltyClient)

    @Test
    fun `returns only brands with an in-effect search downrank`() {
        val downrankedBrand = Token.generate<BRAND>()
        val topShopDisqualifiedBrand = Token.generate<BRAND>()
        val unpenalizedBrand = Token.generate<BRAND>()
        brandPenaltyClient.addPenalty(brandToken = downrankedBrand)
        brandPenaltyClient.addPenalty(
            brandToken = topShopDisqualifiedBrand,
            penaltyType = BrandPenaltyType.TOP_SHOP_DISQUALIFY,
        )

        val result = fetcher.findDownrankedBrands(setOf(downrankedBrand, topShopDisqualifiedBrand, unpenalizedBrand))

        assertThat(result).containsExactly(downrankedBrand)
    }

    @Test
    fun `splits brands into requests of at most 1000`() {
        val brands = List(2001) { Token.generate<BRAND>() }.toSet()
        brandPenaltyClient.addPenalty(brandToken = brands.last())

        val result = fetcher.findDownrankedBrands(brands)

        assertThat(result).containsExactly(brands.last())
        assertThat(brandPenaltyClient.takeGetActivePenaltiesRequests().map { it.brandTokens.size })
            .containsExactly(1000, 1000, 1)
    }

    @Test
    fun `throws when the brands service call fails`() {
        brandPenaltyClient.failAllCalls { IllegalStateException(FAILURE_MESSAGE) }

        assertThatThrownBy { fetcher.findDownrankedBrands(setOf(Token.generate())) }.hasMessage(FAILURE_MESSAGE)
    }
}
