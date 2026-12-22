package com.faire.search_suggestions.producers.typeahead

import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that fetches brand review summaries.
 * Reusable across different search suggestion graphs.
 */
@Singleton
internal class BrandReviewsProducer @Inject constructor(
    private val brandReviewSummaryFetcher: BrandReviewSummaryFetcher,
) : Producer {
    @Produces
    fun produce(
        brands: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<BRAND>, BrandReviewSummary> {
        if (brands.isEmpty()) {
            return mapOf()
        }

        return brandReviewSummaryFetcher.getBrandReviewSummaries(brands.keys)
    }
}
