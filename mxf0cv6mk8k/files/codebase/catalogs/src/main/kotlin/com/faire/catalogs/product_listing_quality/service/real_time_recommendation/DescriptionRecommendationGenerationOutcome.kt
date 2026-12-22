package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error as GenerationError

sealed interface DescriptionRecommendationGenerationOutcome {
    data class APPLIED(val recommendedDescription: String) : DescriptionRecommendationGenerationOutcome
    data class GENERATED(val recommendedDescription: String) : DescriptionRecommendationGenerationOutcome
    data class INELIGIBLE(val reason: GenerationError) : DescriptionRecommendationGenerationOutcome
    data class ERROR(val error: GenerationError) : DescriptionRecommendationGenerationOutcome
    data object CONCURRENCY_CONFLICT : DescriptionRecommendationGenerationOutcome
    data class NOT_FOUND(val productToken: Token<PRODUCT>) : DescriptionRecommendationGenerationOutcome
    data class MISSING_TAXONOMY_TYPE(val productToken: Token<PRODUCT>) : DescriptionRecommendationGenerationOutcome
}
