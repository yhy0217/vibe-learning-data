package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendation
import com.faire.layout.persistence.ListingQualityRecommendationQueries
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
internal class LayoutListingQualityRecommendationsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : ListingQualityRecommendationFetcher {
    override fun getListingQualityRecommendationsReplacedContent(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ListingQualityRecommendation> {
        val titleRecModelVersion = settings.get(TITLE_RECOMMENDATION_ACTIVE_MODEL_VERSION)
        return transactor.callReplicaReadOnly { session ->
            val recommendationMap = mutableMapOf<Token<PRODUCT>, ListingQualityRecommendation>()
            ListingQualityRecommendationQueries.getAppliedListingQualityRecommendationsByProductTokens(session, productTokens)
                .forEach { dbRecommendation ->
                    val savedRecommendation = recommendationMap[dbRecommendation.productToken] ?: ListingQualityRecommendation()
                    val updatedRecommendation =
                        dbRecommendation.toListingQualityRecommendationReplacedContent(
                            recommendation = savedRecommendation,
                            activeTitleRecModelVersion = titleRecModelVersion,
                        )
                    if (!updatedRecommendation.isEmpty()) {
                        recommendationMap[dbRecommendation.productToken] = updatedRecommendation
                    }
                }
            recommendationMap
        }
    }

    private fun DbLayoutProductListingQualityRecommendation.toListingQualityRecommendationReplacedContent(
        recommendation: ListingQualityRecommendation,
        activeTitleRecModelVersion: ProductListingQualityRecommendation.TitleRecommendation.ModelVersion,
    ): ListingQualityRecommendation {
        return when (recommendationType) {
            ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION -> recommendation.copy(
                productTitle = replacedTitle,
                productDescription = replacedDescription,
            )
            ProductListingQualityRecommendation.Type.TITLE -> {
                if (replacedTitleModelVersion == activeTitleRecModelVersion) {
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
            -> recommendation // We don't use the replaced image in layout
            ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING -> recommendation.copy(
                productDescription = replacedDescription,
            )
            ProductListingQualityRecommendation.Type.ENRICHED_IMAGES,
            ProductListingQualityRecommendation.Type.TYPE_UNKNOWN,
            -> recommendation
        }
    }
}
