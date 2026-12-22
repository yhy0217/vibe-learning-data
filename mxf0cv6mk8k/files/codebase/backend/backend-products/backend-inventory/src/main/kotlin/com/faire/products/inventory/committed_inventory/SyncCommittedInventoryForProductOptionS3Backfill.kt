// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.env.Env
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets.getTempEngineeringBucket
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/**
 * The targeted variant of [SyncCommittedInventoryForBrandBackfill]: instead of syncing every
 * product option of a brand, it re-syncs only the product options listed in a CSV file of product
 * option tokens, one per line, in the temp engineering bucket.
 *
 * Committed inventory drifts one product option at a time, so an analytics query can list exactly
 * the options whose committed units disagree with their unfulfilled order items. Syncing that list
 * touches only the rows that need correcting, instead of reading every product option of every
 * brand that happens to own one of them.
 *
 * Unlike [SyncCommittedInventoryForBrandBackfill], internal brands are not excluded: the cohort is
 * an explicit list of product options rather than a database scan, so whoever generates the file
 * decides which brands are in it.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
// This backfill is meant to exist for an indefinite amount of time because it will be used to resolve incorrect
// committed inventory counts.
@NeverNotify
internal class SyncCommittedInventoryForProductOptionS3Backfill @Inject constructor(
    private val committedInventorySyncer: CommittedInventorySyncer,
    private val env: Env,
) : S3DatasourceBackfill<String, SyncCommittedInventoryForProductOptionS3Backfill.Parameters>() {
    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String = getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.productOptionTokensCsvFileName

    override fun validate(config: PrepareBackfillConfig<Parameters>) {
        require(config.parameters.productOptionTokensCsvFileName.isNotBlank()) {
            "productOptionTokensCsvFileName must not be blank"
        }
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val productOptionTokens = records.mapNotNull { parseProductOptionToken(it) }
            if (productOptionTokens.isEmpty()) {
                return@withLoggingContext
            }

            val options = CommittedInventorySyncOptions(
                idempotenceTokenOperation = IDEMPOTENCE_TOKEN_OPERATION,
                backfillId = config.backfillId,
                dryRun = config.dryRun,
                updateOnHandInventory = config.parameters.updateOnHandInventory,
            )

            committedInventorySyncer.syncForProductOptions(productOptionTokens, options)
        }
    }

    private fun parseProductOptionToken(record: String): Token<PRODUCT_OPTION>? {
        val trimmed = record.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        if (!trimmed.isValidTokenOf(PRODUCT_OPTION)) {
            logger.warn("Invalid product option token in record: $record")
            return null
        }
        return trimmed.toToken()
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket, with one product option token per line")
        val productOptionTokensCsvFileName: String,
        @Description(
            "If true, adjusts the on hand inventory by the same amount as the committed inventory " +
                "so the current available inventory does not change. " +
                "If false, only adjusts the committed inventory which would decrease the available inventory.",
        )
        val updateOnHandInventory: Boolean,
    )
}

private const val IDEMPOTENCE_TOKEN_OPERATION = "SyncCommittedInventoryForProductOptionS3Backfill"
