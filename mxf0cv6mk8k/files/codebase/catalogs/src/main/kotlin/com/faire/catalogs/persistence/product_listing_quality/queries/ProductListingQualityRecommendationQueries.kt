package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationTable
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.IS_EXPERIMENT
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.NEW
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.SOFT_DELETED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.yawn.project.YawnProjections

object ProductListingQualityRecommendationQueries :
    EntityWithTokenQueries<
        DbCatalogProductListingQualityRecommendation,
        PRODUCT_LISTING_QUALITY_RECOMMENDATION,
        >(DbCatalogProductListingQualityRecommendation::class.java) {

    /**
     * Finds all [DbCatalogProductListingQualityRecommendation] entities by their tokens.
     *
     * @return a list containing only the entities that were found.
     */
    fun findAllExistingByToken(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>>,
    ): List<DbCatalogProductListingQualityRecommendation> {
        return session.getByTokens(entityClass, tokens)
    }

    /**
     * Returns the recommendation types for [productToken] whose recommendation is in [recommendationState],
     * or an empty list if it has none. See [findAllRecommendationTypesByProductTokens] to resolve several
     * products at once.
     */
    fun findAllRecommendationTypesByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        recommendationState: ProductListingQualityRecommendationState,
    ): List<ProductListingQualityRecommendation.Type> {
        return findAllRecommendationTypesByProductTokens(
            session = session,
            productTokens = listOf(productToken),
            recommendationState = recommendationState,
        )[productToken].orEmpty()
    }

    /**
     * Returns, for each of [productTokens], the recommendation types whose recommendation is in
     * [recommendationState].
     *
     * A product with no matching recommendation is absent from the returned map. A product with several
     * matching recommendations maps to one type per recommendation, in no particular order.
     */
    fun findAllRecommendationTypesByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        recommendationState: ProductListingQualityRecommendationState,
    ): Map<Token<PRODUCT>, List<ProductListingQualityRecommendation.Type>> {
        if (productTokens.isEmpty()) return mapOf()

        return session
            .createYawnProjectedCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendations ->
                addIn(recommendations.productToken, productTokens)
                addEq(recommendations.state, recommendationState)
                project(YawnProjections.pair(recommendations.productToken, recommendations.recommendationType))
            }.list()
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    }

    /**
     * Checks if there is an existing in-progress hero image recommendation for the given product and creation source.
     */
    fun hasExistingNewHeroImageRecommendation(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        creationSource: ProductListingQualityRecommendationCreationSource,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            join(recommendation.heroImageRecommendations)
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.state, NEW)
            addEq(recommendation.creationSource, creationSource)
        }.exists()
    }

    /**
     * Checks if there is an existing hero image recommendation for the given product, image, and creation source.
     */
    fun hasExistingRecommendationForImage(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        imageToken: Token<IMAGE>,
        creationSource: ProductListingQualityRecommendationCreationSource,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            val heroImages = join(recommendation.heroImageRecommendations)
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.state, NEW)
            addEq(recommendation.creationSource, creationSource)
            addEq(heroImages.recommendedImageToken, imageToken)
        }.exists()
    }

    /**
     * Finds applied auto-crop recommendations for a product.
     */
    fun findAppliedAutoCropByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.recommendationType, HERO_IMAGE_AUTO_CROP)
            addEq(recommendation.state, APPLIED)
        }.list()
    }

    /**
     * Finds all APPLIED recommendations for the given product, optionally filtered by type and creation source.
     */
    fun findAppliedByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        type: ProductListingQualityRecommendation.Type? = null,
        source: ProductListingQualityRecommendationCreationSource? = null,
    ): List<DbCatalogProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.state, APPLIED)
            if (type != null) {
                addEq(recommendation.recommendationType, type)
            }
            if (source != null) {
                addEq(recommendation.creationSource, source)
            }
        }.list()
    }

    /**
     * Finds existing in-progress (NEW state) hero image recommendations for the given product.
     * This is used to check if auto-crop recommendations should be marked as stale.
     */
    fun findExistingInProgressHeroImageRecommendations(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            join(recommendation.heroImageRecommendations)
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.state, NEW)
        }.list()
    }

    /**
     * Checks if there are existing description recommendations for the given product, optionally filtered by state.
     */
    fun hasExistingDescriptionRecommendations(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        states: Set<ProductListingQualityRecommendationState> = setOf(),
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            join(recommendation.descriptionRecommendations)
            addEq(recommendation.productToken, productToken)
            addNotEq(recommendation.state, SOFT_DELETED)
            if (states.isNotEmpty()) {
                addIn(recommendation.state, states)
            }
        }.exists()
    }

    /**
     * Finds real-time description recommendations for a product in any of the given states.
     * Used to update recommendation state when a product's description changes
     * (e.g., APPLIED -> REVERTED if the brand restores the original description).
     */
    fun findRealTimeDescriptionRecommendations(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        states: Set<ProductListingQualityRecommendationState>,
    ): List<DbCatalogProductListingQualityRecommendation> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            join(recommendation.descriptionRecommendations)
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.creationSource, REAL_TIME)
            addEq(recommendation.recommendationType, DESCRIPTION)
            addIn(recommendation.state, states)
        }.list()
    }

    /**
     * Finds an existing IS_EXPERIMENT description formatting recommendation for the given product.
     */
    fun findExistingIsExperimentDescriptionFormattingRecommendation(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductListingQualityRecommendation? {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            join(recommendation.descriptionRecommendations)
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.state, IS_EXPERIMENT)
            addEq(recommendation.recommendationType, DESCRIPTION_FORMATTING)
        }.uniqueResult()
    }
}
