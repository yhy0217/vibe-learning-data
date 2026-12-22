package com.faire.layout.persistence

import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

internal object LayoutBrandReviewBannerRecommendationRequestQueries :
    EntityQueries<DbLayoutBrandReviewBannerRecommendationRequest>(
        DbLayoutBrandReviewBannerRecommendationRequest::class.java,
    ) {

    fun getRequestedBrandOrderTokens(
        session: ReadSession,
        brandOrderTokens: Set<Token<BRAND_ORDER>>,
    ): Set<Token<BRAND_ORDER>> {
        if (brandOrderTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(
            DbLayoutBrandReviewBannerRecommendationRequestTable,
        ) { req ->
            addIn(req.brandOrderToken, brandOrderTokens)
            project(req.brandOrderToken)
        }.set().filterNotNull().toSet()
    }

    fun hasRequestBeenSentForBrandOrder(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
        type: ReviewRecommendationRequestType,
    ): Boolean {
        return session.createYawnCriteria(DbLayoutBrandReviewBannerRecommendationRequestTable) { req ->
            addEq(req.brandOrderToken, brandOrderToken)
            addEq(req.type, type)
        }.exists()
    }

    fun getLatestBrandOrderTokenForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        type: ReviewRecommendationRequestType,
    ): Token<BRAND_ORDER>? {
        return session.createYawnProjectedCriteria(
            DbLayoutBrandReviewBannerRecommendationRequestTable,
        ) { req ->
            addEq(req.retailerToken, retailerToken)
            addEq(req.type, type)
            orderDesc(req.sentAt)
            project(req.brandOrderToken)
        }.first()
    }
}
