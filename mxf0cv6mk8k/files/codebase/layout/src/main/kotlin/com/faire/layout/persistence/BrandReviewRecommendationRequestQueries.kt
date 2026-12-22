package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

internal object BrandReviewRecommendationRequestQueries :
    EntityQueries<DbBrandReviewRecommendationRequest>(DbBrandReviewRecommendationRequest::class.java) {

    fun getRequestedBrandOrderTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): Set<Token<BRAND_ORDER>> {
        if (brandOrderTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbBrandReviewRecommendationRequestTable) { req ->
            addIn(req.brandOrderToken, brandOrderTokens)
            project(req.brandOrderToken)
        }.set().filterNotNull().toSet()
    }
}
