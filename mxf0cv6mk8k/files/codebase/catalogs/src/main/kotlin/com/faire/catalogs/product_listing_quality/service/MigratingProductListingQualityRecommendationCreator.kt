package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference.Companion.toCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Service for creating product listing quality hero image recommendations.
 */
@Singleton
class MigratingProductListingQualityRecommendationCreator @Inject internal constructor(
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
) {
    /**
     * Creates a new hero image recommendation for a product.
     *
     * @param productToken The token of the product for which the recommendation is created.
     * @param recommendedHeroImageToken The token of the recommended hero image.
     * @param replacedHeroImageToken The token of the hero image that is being replaced.
     * @param recommendationType The type of the recommendation.
     * @param creationSource The source of the recommendation creation.
     * @param state The state of the recommendation on this creation.
     * @param modelVersion The version of Machine Learning model used to create the recommendation.
     */
    fun createForHeroImage(
        productToken: Token<PRODUCT>,
        recommendedHeroImageToken: Token<IMAGE>,
        replacedHeroImageToken: Token<IMAGE>,
        recommendationType: ProductListingQualityRecommendation.Type,
        creationSource: ProductListingQualityRecommendationCreationSource,
        state: ProductListingQualityRecommendationState = ProductListingQualityRecommendationState.NEW,
        modelVersion: ModelVersion = ModelVersion.MODEL_VERSION_UNKNOWN,
    ): ProductListingQualityRecommendation? {
        return transactor.callPrimary { session ->
            if (state == ProductListingQualityRecommendationState.NEW &&
                ProductListingQualityRecommendationQueries.hasExistingNewHeroImageRecommendation(
                    session = session,
                    productToken = productToken,
                    creationSource = creationSource,
                )
            ) {
                logger.warn("There is an existing NEW hero image recommendation for product $productToken")
                return@callPrimary null
            }

            val currentHeroImageToken = ProductQueries.findByToken(session, productToken).getBestImage()?.token

            if (currentHeroImageToken != replacedHeroImageToken &&
                // If the recommendation is already applied, we don't care about the image change
                state != ProductListingQualityRecommendationState.APPLIED
            ) {
                logger.warn("Product hero image has changed. Skipping recommendation creation for $productToken")
                return@callPrimary null
            }

            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbRecommendation = DbCatalogProductListingQualityRecommendation.createHeroImageRecommendation(
                session = session,
                dbProduct = dbProduct.toCatalogsListingQualityProductReference(),
                recommendedHeroImageToken = recommendedHeroImageToken,
                replacedHeroImageToken = replacedHeroImageToken,
                recommendationType = recommendationType,
                creationSource = creationSource,
                state = state,
                reviewRequired = false,
                modelVersion = modelVersion,
            )

            return@callPrimary wireAdapter.toWire(dbRecommendation)
        }
    }
}
