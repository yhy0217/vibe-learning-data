package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemAmazonSourceResolver.amazonSourcedItemTokens
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewItemAmazonSourceResolverTest {
    private val session = mockk<ReadSession>()
    private val amazonItemToken = Token.generate<MSRP_REVIEW_ITEM>()
    private val brandWebsiteItemToken = Token.generate<MSRP_REVIEW_ITEM>()

    @Test
    fun `returns empty when no review item tokens are given`() {
        assertThat(amazonSourcedItemTokens(session, listOf())).isEmpty()
    }

    @Test
    fun `marks an item Amazon-sourced when any option price row is Amazon`() {
        val amazonPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val brandWebsitePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        mockkObject(MsrpReviewItemQueries, ProductUniverseProductOptionPriceQueries)
        try {
            every { MsrpReviewItemQueries.fetchProductOptionsByTokens(any(), any()) } returns mapOf(
                amazonItemToken to listOf(
                    mockk { every { productUniversePriceToken } returns amazonPriceToken },
                    mockk { every { productUniversePriceToken } returns brandWebsitePriceToken },
                ),
                brandWebsiteItemToken to listOf(
                    mockk { every { productUniversePriceToken } returns brandWebsitePriceToken },
                ),
            )
            every { ProductUniverseProductOptionPriceQueries.findByTokens(any(), any()) } returns listOf(
                mockk {
                    every { token } returns amazonPriceToken
                    every { source } returns ProductUniverseProductOptionPriceSource.AMAZON
                },
                mockk {
                    every { token } returns brandWebsitePriceToken
                    every { source } returns ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
                },
            )

            assertThat(
                amazonSourcedItemTokens(session, listOf(amazonItemToken, brandWebsiteItemToken)),
            ).containsOnly(amazonItemToken)
        } finally {
            unmockkObject(MsrpReviewItemQueries, ProductUniverseProductOptionPriceQueries)
        }
    }
}
