package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestionTable
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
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
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Backfill to revert ACTIVE and APPLIED hero image suggestions for a specific model version,
 * restricted to products in one or more taxonomy types.
 *
 * Example usage:
 * modelVersion=FOCUS_V2
 * taxonomyTypeTokens=abc123,def456
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NeverNotify
internal class RevertHeroImageSuggestionsByTaxonomyTypeBackfill @Inject constructor(
    private val transactor: Transactor,
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
) : YawnParameterizedBackfill<
    DbCatalogListingQualityHeroImageSuggestion,
    RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params,
    >() {

    data class Params(
        @Description("Hero image model version to revert (e.g., FOCUS_V2)")
        val modelVersion: String,
        @Description("Comma-separated Token<TAXONOMY_TYPE> values; only suggestions on products in these taxonomy types are reverted")
        val taxonomyTypeTokens: String,
    )

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val taxonomyTypeTokenSet = parseTaxonomyTypeTokens(config.parameters.taxonomyTypeTokens)
        require(taxonomyTypeTokenSet.isNotEmpty()) {
            "taxonomyTypeTokens must contain at least one valid token"
        }
        ModelVersion.valueOf(config.parameters.modelVersion)
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbCatalogListingQualityHeroImageSuggestion, *> {
        val taxonomyTypeTokenSet = parseTaxonomyTypeTokens(config.parameters.taxonomyTypeTokens)

        val productTokensSubquery = Yawn.createProjectedDetachedCriteria(DbCatalogProductTable) { products ->
            addIn(products.taxonomyTypeToken, taxonomyTypeTokenSet)
            project(products.token)
        }

        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            addIn(table.state, setOf(ACTIVE, APPLIED))
            addEq(table.modelVersion, ModelVersion.valueOf(config.parameters.modelVersion))
            addIn(table.productToken, productTokensSubquery)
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

    private fun parseTaxonomyTypeTokens(raw: String): Set<Token<TAXONOMY_TYPE>> = raw
        .split(",")
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapToSet { it.toToken<TAXONOMY_TYPE>() }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
