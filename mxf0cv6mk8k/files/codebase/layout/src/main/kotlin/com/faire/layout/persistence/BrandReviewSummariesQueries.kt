package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandReviewSummariesQueries : EntityQueries<DbBrandReviewSummary>(DbBrandReviewSummary::class.java) {
    internal fun getBrandReviewSummary(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandReviewSummary? {
        return session.createYawnCriteria(DbBrandReviewSummaryTable) { reviews ->
            addEq(reviews.brandToken, brandToken)
        }.uniqueResult()
    }

    internal fun getBrandReviewSummaries(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbBrandReviewSummary> {
        return session.createYawnCriteria(DbBrandReviewSummaryTable) { reviews ->
            addIn(reviews.brandToken, brandTokens)
        }.list()
    }
}
