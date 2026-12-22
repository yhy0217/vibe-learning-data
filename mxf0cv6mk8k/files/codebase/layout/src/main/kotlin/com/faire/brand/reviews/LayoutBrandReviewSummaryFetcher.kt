package com.faire.brand.reviews

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.BrandReviewSummariesQueries
import com.faire.layout.persistence.DbBrandReviewSummary
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandReviewSummaryFetcher @Inject constructor(
    private val transactor: Transactor,
) : BrandReviewSummaryFetcher {
    override fun getBrandReviewSummary(brandToken: Token<BRAND>): BrandReviewSummary? {
        return transactor.callReplicaReadOnly { session ->
            BrandReviewSummariesQueries.getBrandReviewSummary(session, brandToken)
                ?.let { BrandReviewSummary.fromDbBrandReviewSummary(session, it) }
        }
    }

    override fun getBrandReviewSummaries(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandReviewSummary> {
        return transactor.callReplicaReadOnly { session ->
            BrandReviewSummariesQueries.getBrandReviewSummaries(session, brandTokens)
                .associate { it.brandToken to BrandReviewSummary.fromDbBrandReviewSummary(session, it) }
        }
    }
}

private fun BrandReviewSummary.Companion.fromDbBrandReviewSummary(
    session: ReadSession,
    dbBrandReviewSummary: DbBrandReviewSummary,
): BrandReviewSummary {
    return BrandReviewSummary(
        rating = dbBrandReviewSummary.rating,
        reviewCount = dbBrandReviewSummary.reviewCount,
        reviewCountByRating = dbBrandReviewSummary.reviewCountByRating ?: mapOf(),
        averageRatingByMetricName = mapOf(),
    )
}
