package com.faire.product_detail_page.producers

import com.faire.brand.reviews.BrandRatingFormatter
import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PdpBrandReviewSummaryProducer @Inject constructor(
    private val brandReviewSummaryFetcher: BrandReviewSummaryFetcher,
    private val brandRatingFormatter: BrandRatingFormatter,
) : Producer {
    @Produces
    fun produce(brandToken: Token<BRAND>): BrandReviewSummary? {
        val summary = brandReviewSummaryFetcher.getBrandReviewSummary(brandToken) ?: return null

        return BrandReviewSummary(
            avgRating = brandRatingFormatter.formatBrandRating(summary.rating),
            numberOfReviews = summary.reviewCount,
        )
    }

    internal data class BrandReviewSummary(val avgRating: String, val numberOfReviews: Long)
}
