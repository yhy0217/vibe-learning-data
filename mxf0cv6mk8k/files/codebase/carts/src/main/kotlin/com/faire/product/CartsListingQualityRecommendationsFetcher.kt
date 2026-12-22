package com.faire.product

import com.faire.carts.persistence.ListingQualityRecommendationQueries
import com.faire.carts.persistence.ListingQualityRecommendationQueries.RecommendationsData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityRecommendation
import com.faire.product_listing_quality.ListingQualityRecommendationFetcher
import com.faire.product_listing_quality.isEmpty
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.settings.CoreProductListingQualitySettings.TITLE_RECOMMENDATION_ACTIVE_MODEL_VERSION
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsListingQualityRecommendationsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : ListingQualityRecommendationFetcher {
    override fun getListingQualityRecommendationsReplacedContent(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ListingQualityRecommendation> {
        val activeTitleRecModelVersion = settings.get(TITLE_RECOMMENDATION_ACTIVE_MODEL_VERSION)
        val recommendationMap = mutableMapOf<Token<PRODUCT>, ListingQualityRecommendation>()
        return buildRecommendationMap(productTokens, recommendationMap, activeTitleRecModelVersion)
    }

    private fun buildRecommendationMap(
        productTokens: Set<Token<PRODUCT>>,
        recommendationMap: MutableMap<Token<PRODUCT>, ListingQualityRecommendation>,
        activeTitleRecModelVersion: ProductListingQualityRecommendation.TitleRecommendation.ModelVersion,
    ): MutableMap<Token<PRODUCT>, ListingQualityRecommendation> {
        return transactor.callReplicaReadOnly { session ->
            ListingQualityRecommendationQueries.getAppliedByProductTokens(session, productTokens)
                .forEach { recommendationRequiredData ->
                    val savedRecommendation = recommendationMap[recommendationRequiredData.productToken]
                        ?: ListingQualityRecommendation()
                    val updatedRecommendation = recommendationRequiredData.toListingQualityRecommendationReplacedContent(
                        recommendation = savedRecommendation,
                        activeTitleRecModelVersion = activeTitleRecModelVersion,
                    )
                    if (!updatedRecommendation.isEmpty()) {
                        recommendationMap[recommendationRequiredData.productToken] = updatedRecommendation
                    }
                }
            recommendationMap
        }
    }
}

private fun RecommendationsData.toListingQualityRecommendationReplacedContent(
    recommendation: ListingQualityRecommendation,
    activeTitleRecModelVersion: ProductListingQualityRecommendation.TitleRecommendation.ModelVersion,
): ListingQualityRecommendation {
    return when (recommendationType) {
        ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION -> recommendation.copy(
            productTitle = replacedTitle,
            productDescription = replacedDescription,
        )
        ProductListingQualityRecommendation.Type.TITLE -> {
            if (modelVersion == activeTitleRecModelVersion) {
                // The recommendation is from the correct model version, update its replaced product title
                recommendation.copy(productTitle = replacedTitle)
            } else {
                recommendation
            }
        }
        ProductListingQualityRecommendation.Type.DESCRIPTION -> recommendation.copy(
            productDescription = replacedDescription,
        )
        ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
        ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION,
        ProductListingQualityRecommendation.Type.HERO_IMAGE,
        -> recommendation.copy(
            productHeroImage = replacedImage,
        )
        ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING -> recommendation.copy(
            productDescription = replacedDescription,
        )
        ProductListingQualityRecommendation.Type.ENRICHED_IMAGES,
        ProductListingQualityRecommendation.Type.TYPE_UNKNOWN,
        -> recommendation
    }
}
