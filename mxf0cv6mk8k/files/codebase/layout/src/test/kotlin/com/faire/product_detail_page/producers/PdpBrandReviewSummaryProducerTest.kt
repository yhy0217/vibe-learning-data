package com.faire.product_detail_page.producers

import com.faire.brand.reviews.BrandRatingFormatter
import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RATING = 4.25f

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpBrandReviewSummaryProducerTest {

    private val brandReviewSummaryFetcher = mockk<BrandReviewSummaryFetcher>()
    private val brandRatingFormatter = mockk<BrandRatingFormatter>()
    private val producer = PdpBrandReviewSummaryProducer(
        brandReviewSummaryFetcher = brandReviewSummaryFetcher,
        brandRatingFormatter = brandRatingFormatter,
    )

    private val brandToken = "b_brand".toToken<BRAND>()

    @Test
    fun `produce maps the formatted rating and the review count`() {
        every { brandReviewSummaryFetcher.getBrandReviewSummary(brandToken) } returns summary(reviewCount = 12L)
        every { brandRatingFormatter.formatBrandRating(RATING) } returns "4.3"

        val result = producer.produce(brandToken)!!

        with(result) {
            assertThat(avgRating).isEqualTo("4.3")
            assertThat(numberOfReviews).isEqualTo(12L)
        }
    }

    @Test
    fun `produce returns null when the brand has no review summary`() {
        every { brandReviewSummaryFetcher.getBrandReviewSummary(brandToken) } returns null

        assertThat(producer.produce(brandToken)).isNull()
    }

    @Test
    fun `produce reports a zero review count rather than dropping the summary`() {
        every { brandReviewSummaryFetcher.getBrandReviewSummary(brandToken) } returns summary(reviewCount = 0L)
        every { brandRatingFormatter.formatBrandRating(RATING) } returns "4.3"

        val result = producer.produce(brandToken)!!

        with(result) {
            assertThat(avgRating).isEqualTo("4.3")
            assertThat(numberOfReviews).isEqualTo(0L)
        }
    }

    private fun summary(reviewCount: Long): BrandReviewSummaryFetcher.BrandReviewSummary {
        return BrandReviewSummaryFetcher.BrandReviewSummary(
            rating = RATING,
            reviewCount = reviewCount,
            reviewCountByRating = mapOf(),
            averageRatingByMetricName = mapOf(),
        )
    }
}
