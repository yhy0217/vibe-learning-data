package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageRecentlyViewedRecommendationServiceTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val recentlyViewedProductTokenFetcher = mockk<RecentlyViewedProductTokenFetcher>()
    private val service = ProductPageRecentlyViewedRecommendationService(recentlyViewedProductTokenFetcher)

    private val retailerToken: Token<RETAILER> = "r_test".toToken()

    @Test
    fun `returns null when the retailer has no recently viewed products`() {
        givenRecentlyViewed(listOf())

        assertThat(service.resolveProductTokens(retailerToken, currentProductToken = null)).isNull()
    }

    @Test
    fun `returns null when fewer than the minimum tokens are available`() {
        givenRecentlyViewed(listOf("p1", "p2", "p3", "p4"))

        assertThat(service.resolveProductTokens(retailerToken, currentProductToken = null)).isNull()
    }

    @Test
    fun `returns the recently viewed tokens in order`() {
        givenRecentlyViewed(listOf("p1", "p2", "p3", "p4", "p5", "p6"))

        assertThat(service.resolveProductTokens(retailerToken, currentProductToken = null))
            .containsExactly("p1", "p2", "p3", "p4", "p5", "p6")
    }

    @Test
    fun `excludes the product being viewed`() {
        givenRecentlyViewed(listOf("p1", "p2", "p3", "p4", "p5", "p6"))

        assertThat(service.resolveProductTokens(retailerToken, currentProductToken = "p3"))
            .containsExactly("p1", "p2", "p4", "p5", "p6")
    }

    @Test
    fun `returns null when excluding the product being viewed drops below the minimum`() {
        givenRecentlyViewed(listOf("p1", "p2", "p3", "p4", "p5"))

        assertThat(service.resolveProductTokens(retailerToken, currentProductToken = "p3")).isNull()
    }

    @Test
    fun `caps the carousel at a full page after excluding the product being viewed`() {
        val tokens = (1..21).map { "p$it" }
        givenRecentlyViewed(tokens)

        val result = service.resolveProductTokens(retailerToken, currentProductToken = "p1")

        assertThat(result).hasSize(20)
        assertThat(result).doesNotContain("p1")
    }

    private fun givenRecentlyViewed(tokens: List<String>) {
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(
                retailerToken = retailerToken,
                maxTokens = 21,
            )
        } returns tokens
    }
}
