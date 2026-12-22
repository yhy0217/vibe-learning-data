package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.IS_EXPERIMENT
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING

internal object ListingQualityRecommendationQueries {
    fun getAllByEntityKeys(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>>,
    ): List<DbLayoutProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbLayoutProductListingQualityRecommendationTable) { productListingQuality ->
            addIn(productListingQuality.token, entityKeys)
        }.list()
    }

    fun getAppliedListingQualityRecommendationsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<DbLayoutProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbLayoutProductListingQualityRecommendationTable) { productListingQuality ->
            addIn(productListingQuality.productToken, productTokens)
            addEq(productListingQuality.state, ProductListingQualityRecommendationState.APPLIED)
        }.list()
    }

    fun findDescriptionFormattingRecommendationsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, String> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnCriteria(DbLayoutProductListingQualityRecommendationTable) { recommendations ->
            join(recommendations.descriptionRecommendations)
            addEq(recommendations.recommendationType, DESCRIPTION_FORMATTING)
            addEq(recommendations.state, IS_EXPERIMENT)
            addIn(recommendations.productToken, productTokens)
        }.list()
            .associate { it.productToken to it.descriptionRecommendation!!.recommendedDescription }
    }
}
