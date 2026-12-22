package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer.BrandReviewRating
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BrandReviewData(val avgRating: String?, val reviewCount: Long?)

@Singleton
@RunOnRequestThread
internal class ProductTileBrandReviewDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        averageBrandRatingByBrandToken: Map<Token<BRAND>, BrandReviewRating>,
        brandReviewSummaries: Map<Token<BRAND>, BrandReviewSummary>,
    ): Map<Token<BRAND>, BrandReviewData> {
        return (averageBrandRatingByBrandToken.keys + brandReviewSummaries.keys).associateWith { brandToken ->
            BrandReviewData(
                avgRating = averageBrandRatingByBrandToken[brandToken]?.reviewRating,
                reviewCount = brandReviewSummaries[brandToken]?.reviewCount,
            )
        }
    }
}
