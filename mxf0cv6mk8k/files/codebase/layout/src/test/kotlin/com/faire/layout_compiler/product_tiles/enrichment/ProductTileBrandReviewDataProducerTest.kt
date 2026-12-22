package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer.BrandReviewRating
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val AVG_RATING = "4.5"
private const val REVIEW_COUNT = 12L
private const val SUMMARY_RATING = 3.0f

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileBrandReviewDataProducerTest {
    private val producer = ProductTileBrandReviewDataProducer()

    private val brandToken = Token.generate<BRAND>()

    @Test
    @Requirement("TILEENRICH-10")
    fun `combines brand ratings and review summaries by brand`() {
        val underMinimumBrandToken = Token.generate<BRAND>()

        val brandReviews = producer.produces(
            averageBrandRatingByBrandToken = mapOf(brandToken to BrandReviewRating(reviewRating = AVG_RATING)),
            brandReviewSummaries = mapOf(
                brandToken to brandReviewSummary(),
                underMinimumBrandToken to brandReviewSummary(),
            ),
        )

        assertThat(brandReviews).isEqualTo(
            mapOf(
                brandToken to BrandReviewData(avgRating = AVG_RATING, reviewCount = REVIEW_COUNT),
                underMinimumBrandToken to BrandReviewData(avgRating = null, reviewCount = REVIEW_COUNT),
            ),
        )
    }

    private fun brandReviewSummary(): BrandReviewSummary {
        return BrandReviewSummary(
            rating = SUMMARY_RATING,
            reviewCount = REVIEW_COUNT,
            reviewCountByRating = mapOf(),
            averageRatingByMetricName = mapOf(),
        )
    }
}
