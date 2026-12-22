package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataResetter
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)

private val gson = Gson()
private val EXTERNAL_ID_LIST_TYPE = object : TypeToken<List<String?>>() {}.type

/**
 * One-shot remediation backfill for FD-353254.
 *
 * When a brand restructures its Shopify catalog (e.g. multi-variant products split into one product per color) and
 * deletes the previously merged Faire listings, its live Shopify products become orphaned: their
 * [DbBrandProductOptionMatch]es are pinned to DELETED_FROM_FAIRE/DELETED because
 * [DbBrandProductOptionMatch.recomputeMatchStatus] keeps them there while the Faire product/option is soft-deleted, and
 * the "variant import paused" flag ([DbBrandPosProductOptionImportMetadata.wasMatchedAfterLastMadeAvailable]) is stuck
 * true because it is only reset on a POS-option delete, never on a Faire delete. Puller resync cannot self-heal these.
 *
 * For each non-deleted POS product of the scoped brand this backfill:
 *  1. skips products that are already healthy (at least one live MATCHED match to a non-deleted Faire product);
 *  2. recomputes any lingering MATCHED-but-Faire-deleted "ghost" matches so none block re-creation (mirrors
 *     [MarkGhostMatchesAsFaireDeletedBackfill]);
 *  3. resets the import metadata paused flag for every live POS option (mirrors
 *     [BrandPosProductOptionImportMetadataResetter.resetToUnlinked]); and
 *  4. publishes a [CreateFaireBrandProductJob] so the product is re-created on Faire.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@NeverNotify
internal class ResurrectOrphanedShopifyProductsBackfill @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : YawnParameterizedBackfill<DbPosProduct, ResurrectOrphanedShopifyProductsBackfill.Params>() {

    data class Params(
        @Description("The RETAILER_POS_BRAND_LINK token of the brand whose orphaned Shopify products should be resurrected.")
        val brandLinkToken: String,
        @Description(
            "Optional comma-separated or JSON-array list of POS product external ids to narrow the run to specific " +
                "products. When omitted, all non-deleted POS products for the brand are scoped.",
        )
        val posProductExternalIds: String? = null,
    )

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosProduct, *> {
        val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
        val posLinkId = BrandLinkQueries.findByToken(session, brandLinkToken).pos_link.id
        val externalIds = parseExternalIds(config.parameters.posProductExternalIds)

        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            addEq(posProducts.pos_link_id, posLinkId)
            addEq(posProducts.deleted, false)
            if (externalIds != null) {
                require(externalIds.isNotEmpty()) { "posProductExternalIds was provided but resolved to an empty list" }
                addIn(posProducts.external_id, externalIds)
            }
        }
    }

    /**
     * Processes each POS product key. A retriable failure (only publishing today) is logged and deferred, then rethrown
     * after the whole batch has been attempted so Backfila retries it; that is safe because every step re-checks current
     * state and skips work already done. Any other exception is rethrown immediately.
     */
    override fun runBatch(keys: List<Id<DbPosProduct>>, config: BackfillConfig<Params>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
            val (brandLinkId, posLinkId) = transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
                dbBrandLink.id to dbBrandLink.pos_link.id
            }

            var retriableFailure: RetriableResurrectOrphanedShopifyProductsException? = null
            for (posProductId in keys) {
                try {
                    processPosProduct(
                        brandLinkToken = brandLinkToken,
                        brandLinkId = brandLinkId,
                        posLinkId = posLinkId,
                        posProductId = posProductId,
                        dryRun = config.dryRun,
                    )
                } catch (e: RetriableResurrectOrphanedShopifyProductsException) {
                    logger.warn(
                        throwable = e,
                        message = "Retriable failure resurrecting orphaned POS product; will retry the batch after finishing it",
                        metadata = mapOf("posProductId" to posProductId),
                    )
                    retriableFailure = retriableFailure ?: e
                }
            }
            retriableFailure?.let { throw it }
        }
    }

    private fun processPosProduct(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
        posProductId: Id<DbPosProduct>,
        dryRun: Boolean,
    ) {
        val context = mapOf(
            "posProductId" to posProductId,
            "brandLinkToken" to brandLinkToken,
            "dryRun" to dryRun,
        )

        val readState = transactor.callPrimaryReadOnly { session ->
            val matches = ResurrectOrphanedShopifyProductsBackfillQueries.findMatchesForPosProduct(
                session = session,
                brandLinkId = brandLinkId,
                posProductId = posProductId,
            )
            val (ghostMatches, faireLiveMatches) = matches
                .filter { it.match_status == MatchStatus.MATCHED }
                .partition { match ->
                    match.faire_product_option.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED ||
                        match.faire_product_option.product.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED
                }
            val hasDeletedFromFaireMatch = matches.any {
                it.match_status == MatchStatus.DELETED_FROM_FAIRE || it.match_status == MatchStatus.DELETED
            }
            val liveOptionIds = PosProductOptionQueries.findIdsByProductIds(
                session = session,
                posLinkId = posLinkId,
                productIds = setOf(posProductId),
            )[posProductId].orEmpty()
            ReadState(
                hasLiveMatch = faireLiveMatches.any { it.pos_product_option?.deleted == false },
                isOrphaned = ghostMatches.isNotEmpty() || hasDeletedFromFaireMatch,
                ghostMatchIds = ghostMatches.map { it.id },
                liveOptionIds = liveOptionIds,
            )
        }

        if (readState.hasLiveMatch) {
            logger.info(
                "Skipping healthy POS product: already matched to a live Faire product",
                context,
            )
            return
        }

        if (!readState.isOrphaned) {
            logger.info(
                "Skipping POS product: no DELETED_FROM_FAIRE/DELETED match, so not orphaned by a Faire deletion",
                context,
            )
            return
        }

        if (dryRun) {
            logger.info(
                "[dry-run] would resurrect posProductId=$posProductId options=${readState.liveOptionIds.size}",
                context + mapOf("ghostMatchCount" to readState.ghostMatchIds.size),
            )
            return
        }

        val recomputedGhostCount = transactor.callPrimary { session ->
            var recomputed = 0
            for (matchId in readState.ghostMatchIds) {
                val match = session.load(matchId)
                if (match.recomputeMatchStatus()) {
                    session.update(match)
                    recomputed++
                }
            }
            for (optionId in readState.liveOptionIds) {
                BrandPosProductOptionImportMetadataResetter.resetToUnlinked(
                    session = session,
                    brandLinkId = brandLinkId,
                    posProductOptionId = optionId,
                    createIfMissing = true,
                )
            }
            recomputed
        }

        publishCreateJob(brandLinkToken, posProductId)
        logger.info(
            "Resurrected orphaned POS product",
            context + mapOf(
                "recomputedGhostCount" to recomputedGhostCount,
                "resetOptionCount" to readState.liveOptionIds.size,
            ),
        )
    }

    private fun publishCreateJob(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
    ) {
        try {
            jobPublisher.publish(
                CreateFaireBrandProductJob(
                    brandLinkToken = brandLinkToken,
                    posProductId = posProductId,
                ),
            )
        } catch (e: Exception) {
            throw RetriableResurrectOrphanedShopifyProductsException(
                "Failed to publish CreateFaireBrandProductJob for posProductId=$posProductId",
                e,
            )
        }
    }

    private fun parseExternalIds(raw: String?): List<String>? {
        if (raw == null) {
            return null
        }
        val trimmed = raw.trim()
        return if (trimmed.startsWith("[")) {
            gson.fromJson<List<String?>>(trimmed, EXTERNAL_ID_LIST_TYPE).filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    private data class ReadState(
        val hasLiveMatch: Boolean,
        val isOrphaned: Boolean,
        val ghostMatchIds: List<Id<DbBrandProductOptionMatch>>,
        val liveOptionIds: List<Id<DbPosProductOption>>,
    )
}

internal class RetriableResurrectOrphanedShopifyProductsException(
    message: String,
    cause: Throwable,
) : RuntimeException(message, cause)
