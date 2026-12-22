package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference.Companion.toCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.api.InSessionProductUpdater
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.IS_EXPERIMENT
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.DESCRIPTION_FORMATTING
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Creates description formatting recommendations
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsDescriptionFormattingRecommendationCreator @Inject constructor(
    private val transactor: Transactor,
    private val inSessionProductUpdater: InSessionProductUpdater,
) {
    fun createRecommendation(
        productToken: Token<PRODUCT>,
        formattedDescription: String,
        originalDescription: String,
        shouldApplyRecommendation: Boolean,
    ): CreationResult {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            if (isBrandExcluded(session, dbProduct)) {
                return@callPrimary CreationResult.Skip(
                    "Brand ${dbProduct.brandToken} is excluded from description formatting for $productToken",
                )
            }

            // Verify the original description matches the current product description
            val currentDescription = dbProduct.description ?:
                return@callPrimary CreationResult.Skip("Existing description is null for $productToken")

            if (currentDescription != originalDescription) {
                logger.info(
                    "Product description has changed since recommendation was generated",
                    mapOf(
                        "productToken" to productToken,
                        "currentDescription" to (currentDescription),
                        "originalDescription" to originalDescription,
                    ),
                )
                return@callPrimary CreationResult.Skip(
                    "Product description has changed since recommendation was generated for $productToken",
                )
            }

            // Mark any existing IS_EXPERIMENT recommendation as STALE before creating a new one
            val existingRecommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(
                    session = session,
                    productToken = productToken,
                )

            if (existingRecommendation != null) {
                logger.info(
                    "Marking existing IS_EXPERIMENT description formatting recommendation as STALE",
                    mapOf("productToken" to productToken, "existingToken" to existingRecommendation.token),
                )
                existingRecommendation.markStale()
                session.update(existingRecommendation)
            }

            val recommendation = DbCatalogProductListingQualityRecommendation.createDescriptionFormattingRecommendation(
                session = session,
                dbProduct = dbProduct.toCatalogsListingQualityProductReference(),
                recommendedDescription = formattedDescription,
                replacedDescription = originalDescription,
                creationSource = OFFLINE,
                state = IS_EXPERIMENT,
            )

            if (shouldApplyRecommendation) {
                applyRecommendation(
                    session = session,
                    recommendation = recommendation,
                    formattedDescription = formattedDescription,
                    dbProduct = dbProduct,
                )
            }

            CreationResult.Success
        }
    }

    private fun isBrandExcluded(session: WriteSession, dbProduct: DbCatalogProduct): Boolean {
        return ListingQualityBrandFeatureExclusionQueries.exists(
            session = session,
            brandToken = dbProduct.brandToken,
            featureType = DESCRIPTION_FORMATTING,
        )
    }

    private fun applyRecommendation(
        session: WriteSession,
        recommendation: DbCatalogProductListingQualityRecommendation,
        formattedDescription: String,
        dbProduct: DbCatalogProduct,
    ) {
        recommendation.markApplied()
        session.update(recommendation)

        inSessionProductUpdater.updateProductInSessionInternal(
            session = session,
            updateProductRequest = ProductUpdate(
                product = BrandProductUpdate(
                    token = dbProduct.token.id,
                    brandToken = dbProduct.brandToken.id,
                    description = formattedDescription,
                    lifecycleState = dbProduct.states.lifecycleState,
                    updateMask = FieldMaskBuilder.build(BrandProductUpdate::description),
                ),
            ),
            source = ProductCreationSource(
                createdBy = Product.CreatedBy.FAIRE,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.CONTENT_RECOMMENDATION,
            ),
        )
    }

    sealed interface CreationResult {
        data object Success : CreationResult
        data class Skip(val reason: String) : CreationResult
    }
}
