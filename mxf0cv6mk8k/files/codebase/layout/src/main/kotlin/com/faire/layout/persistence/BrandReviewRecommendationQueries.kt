package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

internal object BrandReviewRecommendationQueries {
    fun getActiveBrandOrderTokensForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND_ORDER>> {
        return session.createYawnProjectedCriteria(DbBrandReviewRecommendationTable) { rec ->
            addEq(rec.retailerToken, retailerToken)
            addIsNull(rec.deletedAt)
            project(rec.brandOrderToken)
        }.set()
    }
}
