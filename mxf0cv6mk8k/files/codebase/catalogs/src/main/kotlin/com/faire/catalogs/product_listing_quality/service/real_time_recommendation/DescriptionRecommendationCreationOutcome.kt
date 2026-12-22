package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION

sealed interface DescriptionRecommendationCreationOutcome {
    data class CREATED(
        val recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ) : DescriptionRecommendationCreationOutcome

    data class SKIPPED(val message: String) : DescriptionRecommendationCreationOutcome

    data class ERROR(val message: String) : DescriptionRecommendationCreationOutcome
}
