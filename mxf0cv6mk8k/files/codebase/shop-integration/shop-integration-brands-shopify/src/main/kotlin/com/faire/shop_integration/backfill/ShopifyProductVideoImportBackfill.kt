package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState.LINKED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductVideoClient
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.ceil

private val logger = Logger.getLogger(ProductArea.VIDEOS)

private const val MAX_IMPORT_BATCH_ID_LENGTH = 100
private const val DEFAULT_MAX_FILE_SIZE_BYTES = 1_000_000_000L
private const val MAX_ALLOWED_FILE_SIZE_BYTES = 2_000_000_000L
private const val DEFAULT_MIN_DURATION_MS = 1_000
private const val DEFAULT_MAX_DURATION_MS = 600_000

@Singleton
@TagProductArea(ProductArea.VIDEOS)
@NeverNotify
internal class ShopifyProductVideoImportBackfill @Inject constructor(
    private val transactor: Transactor,
    private val linkImporter: ShopifyProductVideoLinkImporter,
) : YawnParameterizedBackfill<DbPosProduct, ShopifyProductVideoImportBackfill.Params>() {

    data class Params(
        @Description(
            "Identifier recorded on every imported video (max $MAX_IMPORT_BATCH_ID_LENGTH characters). " +
                "Also scopes the in-memory skip list of unusable Shopify links to this run.",
        )
        val importBatchId: String,
        @Description("Largest Shopify video file that may be selected, in bytes.")
        val maxFileSizeBytes: Long = DEFAULT_MAX_FILE_SIZE_BYTES,
        @Description("Shortest Shopify video that may be selected, in milliseconds.")
        val minDurationMs: Int = DEFAULT_MIN_DURATION_MS,
        @Description("Longest Shopify video that may be selected, in milliseconds.")
        val maxDurationMs: Int = DEFAULT_MAX_DURATION_MS,
        @Description(
            "Comma-separated POS link tokens. Restricts the run to those links; empty means every active link.",
        )
        val posLinkTokens: String = "",
    ) {
        fun runType(): ShopifyProductVideoImportOutcomeMetric.RunType {
            return if (posLinkTokenList().isEmpty()) {
                ShopifyProductVideoImportOutcomeMetric.RunType.FULL
            } else {
                ShopifyProductVideoImportOutcomeMetric.RunType.PILOT
            }
        }

        fun posLinkTokenList(): List<String> {
            return posLinkTokens.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosProduct, *> {
        validate(config.parameters)

        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            val posLinks = join(posProducts.pos_link)
            addEq(posProducts.deleted, false)
            addEq(posLinks.linkState, LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            val posLinkTokens = config.parameters.posLinkTokenList()
            if (posLinkTokens.isNotEmpty()) {
                addIn(posLinks.token, posLinkTokens.map { it.toToken<RETAILER_POS_LINK>() })
            }
        }
    }

    override fun runBatch(keys: List<Id<DbPosProduct>>, config: BackfillConfig<Params>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val counter = VideoImportOutcomeCounter()
            var completed = false
            try {
                importBatch(keys, config, counter)
                completed = true
            } finally {
                logger.info(
                    "Shopify product video import batch summary",
                    mapOf<String, Any>(
                        "importBatchId" to config.parameters.importBatchId,
                        "dryRun" to config.dryRun,
                        "completed" to completed,
                        "firstPosProductId" to keys.first(),
                        "lastPosProductId" to keys.last(),
                    ) + counter.toLogMetadata(),
                )
                counter.emitMetrics(config.parameters.runType(), config.dryRun, completed)
            }
        }
    }

    override fun backfill(
        session: WriteSession,
        entity: DbPosProduct,
        config: BackfillConfig<Params>,
    ) {
        error("ShopifyProductVideoImportBackfill processes POS products in runBatch")
    }

    private fun importBatch(
        keys: List<Id<DbPosProduct>>,
        config: BackfillConfig<Params>,
        counter: VideoImportOutcomeCounter,
    ) {
        val params = config.parameters
        val batch = transactor.callPrimaryReadOnly { session ->
            ShopifyProductVideoImportCandidateQueries.loadBatch(session, keys)
        }
        counter.add(VideoImportOutcome.POS_PRODUCT, batch.posProductCount)
        counter.add(VideoImportOutcome.UNMATCHED_PRODUCT, batch.unmatchedCount)
        counter.add(VideoImportOutcome.AMBIGUOUS_MATCH, batch.ambiguousMatchCount)
        counter.add(VideoImportOutcome.INVALID_SHOPIFY_PRODUCT_ID, batch.invalidShopifyProductIdCount)
        counter.add(VideoImportOutcome.MISSING_LINK_CREDENTIALS, batch.missingLinkCredentialsCount)
        counter.add(VideoImportOutcome.BRAND_NOT_ACTIVELY_LINKED, batch.brandNotActivelyLinkedCount)

        val candidatesByLink = batch.candidates.groupBy { it.posLinkToken }
        counter.add(VideoImportOutcome.POS_LINK_IN_BATCH, candidatesByLink.size)

        if (config.dryRun) {
            counter.add(
                VideoImportOutcome.SHOPIFY_PRODUCT_BATCH_WOULD_BE_FETCHED,
                candidatesByLink.values.sumOf { batchesNeeded(it.size) },
            )
            return
        }

        val limits = ShopifyProductVideoSelector.Limits(
            maxFileSizeBytes = params.maxFileSizeBytes,
            minDurationMs = params.minDurationMs,
            maxDurationMs = params.maxDurationMs,
        )
        for ((posLinkToken, candidates) in candidatesByLink) {
            linkImporter.importForLink(posLinkToken, candidates, params.importBatchId, limits, counter)
        }
    }

    private fun validate(params: Params) {
        require(params.importBatchId.isNotBlank() && params.importBatchId.length <= MAX_IMPORT_BATCH_ID_LENGTH) {
            "importBatchId must be 1 to $MAX_IMPORT_BATCH_ID_LENGTH characters"
        }
        require(params.maxFileSizeBytes in 1..MAX_ALLOWED_FILE_SIZE_BYTES) {
            "maxFileSizeBytes must be between 1 and $MAX_ALLOWED_FILE_SIZE_BYTES"
        }
        require(params.posLinkTokens.isEmpty() || params.posLinkTokenList().isNotEmpty()) {
            "posLinkTokens must list at least one token, or be empty to run for every link"
        }
        require(params.minDurationMs in 0..params.maxDurationMs) {
            "minDurationMs must be between 0 and maxDurationMs"
        }
    }

    private fun batchesNeeded(productCount: Int): Int {
        return ceil(productCount.toDouble() / ShopifyGraphQLProductVideoClient.MAX_PRODUCT_IDS).toInt()
    }
}
