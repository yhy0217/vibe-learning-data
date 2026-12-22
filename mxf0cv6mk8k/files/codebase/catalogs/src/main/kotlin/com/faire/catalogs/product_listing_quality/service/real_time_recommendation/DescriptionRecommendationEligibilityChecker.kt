package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_BRAND
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_EXISTING_RECOMMENDATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_GOOD_DESCRIPTION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_TAXONOMY_TYPE
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_TITLE_LENGTH
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS
import com.faire.settings.CatalogsListingQualityMigratingSettings.TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MINIMUM_TITLE_LENGTH = 10
private const val GOOD_DESCRIPTION_MIN_LENGTH = 50

@Singleton
class DescriptionRecommendationEligibilityChecker @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) {
    fun checkEligibility(product: ProductView): AdminGenerateRealTimeDescriptionRecommendationResponse.Error? {
        if (product.description.length >= GOOD_DESCRIPTION_MIN_LENGTH) {
            return INELIGIBLE_GOOD_DESCRIPTION
        }

        // In the future, we might want to allow re-generating recommendations if something substantial changed.
        // But for now, we always skip products with existing recommendations (even if reverted), as we believe
        // that the value of regeneration is low and not worth the extra logic to detect "substantial change".
        if (product.hasExistingDescriptionRecommendation) {
            return INELIGIBLE_EXISTING_RECOMMENDATION
        }

        // TODO: non-English descriptions

        // TODO: products with low resolution images

        if (product.name.length < MINIMUM_TITLE_LENGTH) {
            return INELIGIBLE_TITLE_LENGTH
        }

        if (product.taxonomyType in settings.get(TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS)) {
            return INELIGIBLE_TAXONOMY_TYPE
        }

        if (isBrandExcludedFromDescriptionRecommendations(product.brand.token)) {
            return INELIGIBLE_BRAND
        }

        return null
    }

    private fun isBrandExcludedFromDescriptionRecommendations(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ListingQualityBrandFeatureExclusionQueries.exists(
                session = session,
                brandToken = brandToken,
                featureType = DESCRIPTION_RECOMMENDATIONS,
            )
        }
    }
}
