package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

internal object BrandReviewQueries : EntityQueries<DbBrandReview>(DbBrandReview::class.java) {
    internal fun singleOrNullByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): DbBrandReview? {
        return session.createYawnCriteria(DbBrandReviewTable) { review ->
            addEq(review.brandOrderToken, brandOrderToken)
            addEq(review.deleted, false)
        }.uniqueResult()
    }

    fun getReviewedBrandOrderTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): Set<Token<BRAND_ORDER>> {
        if (brandOrderTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbBrandReviewTable) { review ->
            addIn(review.brandOrderToken, brandOrderTokens)
            addEq(review.deleted, false)
            project(review.brandOrderToken)
        }.set().filterNotNull().toSet()
    }
}
