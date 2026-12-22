package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation

/**
 * Provides methods to check the source of truth for any operations related to
 * product listing quality recommendations.
 * Can be called from either monolith or catalogs, since it uses the current app name in the check.
 */
interface ListingQualityRecommendationSourceOfTruthChecker {
    fun isSourceOfTruth(
        brandToken: Token<BRAND>,
        recommendationType: ProductListingQualityRecommendation.Type,
        recommendationCreationSource: ProductListingQualityRecommendationCreationSource,
    ): Boolean

    fun setBackendAsSourceOfTruthForAutoCropRecommendations()
}
