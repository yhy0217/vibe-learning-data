package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.NoParameters
import com.faire.api.BadRequestException
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationTable
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator.CreationResult
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator.CreationResult.Skip
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.persistence.load
import com.faire.product.exceptions.ProductValidationException
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.IS_EXPERIMENT
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Backfill that re-processes existing [IS_EXPERIMENT] [DESCRIPTION_FORMATTING] recommendations through
 * [CatalogsDescriptionFormattingRecommendationCreator.createRecommendation], applying them to the product description.
 * Re-runs are idempotent: the existing recommendation is marked STALE before a fresh one is created. Recommendations
 * that can no longer be applied (e.g. the product description has since changed) are marked STALE so they are not
 * reprocessed on subsequent runs.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NeverNotify
internal class DescriptionFormattingRecommendationBackfill @Inject constructor(
    private val transactor: Transactor,
    private val descriptionFormattingRecommendationCreator: CatalogsDescriptionFormattingRecommendationCreator,
) : YawnParameterizedBackfill<DbCatalogProductListingQualityRecommendation, NoParameters>() {

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): EntityYawnQueryBuilder<DbCatalogProductListingQualityRecommendation, *> {
        return session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            addEq(recommendation.recommendationType, DESCRIPTION_FORMATTING)
            addEq(recommendation.state, IS_EXPERIMENT)
        }
    }

    override fun runBatch(
        keys: List<Id<DbCatalogProductListingQualityRecommendation>>,
        config: BackfillConfig<NoParameters>,
    ) {
        for (recommendationId in keys) {
            processOne(recommendationId, config.dryRun)
        }

        if (config.dryRun) {
            logger.info(
                "Dry run processed description formatting recommendation candidates",
                mapOf("batchSize" to keys.size),
            )
        }
    }

    private fun processOne(
        recommendationId: Id<DbCatalogProductListingQualityRecommendation>,
        dryRun: Boolean,
    ) {
        if (dryRun) {
            return
        }

        val candidate = loadCandidate(recommendationId) ?: return

        if (createRecommendation(candidate) is Skip) {
            markStale(recommendationId)
        }
    }

    private fun markStale(recommendationId: Id<DbCatalogProductListingQualityRecommendation>) {
        transactor.callPrimary { session ->
            val recommendation = session.load<DbCatalogProductListingQualityRecommendation>(recommendationId)

            recommendation.markStale()

            session.update(recommendation)
        }
    }

    private fun loadCandidate(
        recommendationId: Id<DbCatalogProductListingQualityRecommendation>,
    ): Candidate? = transactor.callPrimaryReadOnly { session ->
        val recommendation = session.load<DbCatalogProductListingQualityRecommendation>(recommendationId)
        val descriptionRecommendation = recommendation.descriptionRecommendation
            ?: return@callPrimaryReadOnly null
        val originalDescription = descriptionRecommendation.replacedDescription
            ?: return@callPrimaryReadOnly null

        Candidate(
            productToken = recommendation.productToken,
            formattedDescription = descriptionRecommendation.recommendedDescription,
            originalDescription = originalDescription,
        )
    }

    private fun createRecommendation(candidate: Candidate): CreationResult =
        try {
            descriptionFormattingRecommendationCreator.createRecommendation(
                productToken = candidate.productToken,
                formattedDescription = candidate.formattedDescription,
                originalDescription = candidate.originalDescription,
                shouldApplyRecommendation = true,
            )
        } catch (e: ProductValidationException) {
            skipForFailedProductValidation(candidate, e)
        } catch (e: BadRequestException) {
            skipForFailedProductValidation(candidate, e)
        }

    private fun skipForFailedProductValidation(candidate: Candidate, e: Exception): Skip {
        logger.warn(
            e,
            "Skipping description formatting recommendation whose product no longer passes validation",
            mapOf("productToken" to candidate.productToken),
        )
        return Skip("Product validation failed for ${candidate.productToken}")
    }

    private data class Candidate(
        val productToken: Token<PRODUCT>,
        val formattedDescription: String,
        val originalDescription: String,
    )
}
