package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestionTable
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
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
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Backfill to revert ACTIVE hero image suggestions for a specific model version.
 *
 * The intent of this backfill is to clean up suggestions created after the completion of an experiment for a given model version, when
 * the experiment results indicate that the suggestions should not be applied. This allows us to maintain a clean state in the system.
 *
 * This backfill:
 * - Accepts a single model version as parameter
 * - Processes only ACTIVE suggestions (not APPLIED)
 * - Marks suggestions as REVERTED
 * - Removes suggestion tags and crop tags as appropriate
 *
 * For ACTIVE suggestions:
 * - SWAP type: Removes suggested hero image tag from the suggested image
 * - CROP type: Removes crop tags
 *
 * Example usage:
 * modelVersion=FOCUS_V2
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NeverNotify
internal class RevertHeroImageSuggestionsByModelVersionBackfill @Inject constructor(
    private val transactor: Transactor,
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
) : YawnParameterizedBackfill<DbCatalogListingQualityHeroImageSuggestion, RevertHeroImageSuggestionsByModelVersionBackfill.Params>() {

    data class Params(
        @Description("Model version to revert (e.g., FOCUS_V2)")
        val modelVersion: String,
    )

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogListingQualityHeroImageSuggestion, *> {
        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            addEq(table.state, ACTIVE)
            addEq(table.modelVersion, ModelVersion.valueOf(config.parameters.modelVersion))
        }
    }

    override fun runBatch(
        keys: List<Id<DbCatalogListingQualityHeroImageSuggestion>>,
        config: BackfillConfig<Params>,
    ) {
        for (suggestionId in keys) {
            try {
                val (productToken, modelVersion, type, state) = transactor.callPrimaryReadOnly { session ->
                    val suggestion = session.load<DbCatalogListingQualityHeroImageSuggestion>(suggestionId)
                    Tuple4(
                        suggestion.productToken,
                        suggestion.modelVersion,
                        suggestion.type,
                        suggestion.state,
                    )
                }

                val logPrefix = if (config.dryRun) "[DRY RUN]" else ""
                logger.info(
                    "$logPrefix Reverting suggestion",
                    mapOf(
                        "productToken" to productToken,
                        "modelVersion" to modelVersion,
                        "type" to type,
                        "state" to state,
                    ),
                )

                if (!config.dryRun) {
                    // Use the manager to handle the reversion
                    heroImageSuggestionsManager.revertSuggestion(productToken, modelVersion)

                    logger.info(
                        "Successfully reverted suggestion",
                        mapOf(
                            "productToken" to productToken,
                            "modelVersion" to modelVersion,
                            "type" to type,
                            "state" to state,
                        ),
                    )
                }
            } catch (e: Exception) {
                logger.error(e) { "Failed to process suggestion ID $suggestionId" }
            }
        }
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
