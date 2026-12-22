package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.env.ServiceName
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealListingQualityRecommendationSourceOfTruthChecker @Inject constructor(
    serviceName: ServiceName,
) : ListingQualityRecommendationSourceOfTruthChecker {
    private val isCurrentlyInCatalogsService = serviceName.serviceName == CatalogsMigratingListingQualityModule.CATALOGS_APP_NAME
    private var autoCropEnabledInCatalogs = true

    override fun isSourceOfTruth(
        brandToken: Token<TokenType.BRAND>,
        recommendationType: ProductListingQualityRecommendation.Type,
        recommendationCreationSource: ProductListingQualityRecommendationCreationSource,
    ): Boolean {
        return isCurrentlyInCatalogsService ==
            featureIsEnabledInCatalogs(recommendationType, recommendationCreationSource)
    }

    private fun featureIsEnabledInCatalogs(
        recommendationType: ProductListingQualityRecommendation.Type,
        recommendationCreationSource: ProductListingQualityRecommendationCreationSource,
    ): Boolean {
        if (recommendationType == DESCRIPTION_FORMATTING) {
            return true
        }

        if (recommendationType == DESCRIPTION && recommendationCreationSource == REAL_TIME) {
            return true
        }

        if (recommendationType !in listOf(HERO_IMAGE_AUTO_CROP, HERO_IMAGE_SUGGESTION)) {
            return false
        }

        return autoCropEnabledInCatalogs
    }

    override fun setBackendAsSourceOfTruthForAutoCropRecommendations() {
        this.autoCropEnabledInCatalogs = false
    }
}
