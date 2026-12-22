// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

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
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets.getTempEngineeringBucket
import com.faire.persistence.Transactor
import com.faire.product.inventory.ProductOptionInventoryUnitQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@NotifyAfter("2027-01-15")
internal class RecomputeCombinedOptionInventoryS3Backfill @Inject constructor(
    private val transactor: Transactor,
    private val env: Env,
) : S3DatasourceBackfill<String, RecomputeCombinedOptionInventoryS3Backfill.Parameters>() {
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
        val productOptionTokens = records.mapNotNullTo(mutableSetOf()) { parseProductOptionToken(it) }
        if (productOptionTokens.isEmpty() || config.dryRun) {
            return
        }

        val changedCount = transactor.callPrimary { session ->
            ProductOptionInventoryUnitQueries.listFromProductOptionTokens(session, productOptionTokens)
                .count { unit ->
                    val before = unit.replicatedOnHandUnits to unit.replicatedCommittedUnits
                    unit.replicateInventoryComponents()
                    before != unit.replicatedOnHandUnits to unit.replicatedCommittedUnits
                }
        }
        logger.info(
            "Recomputed combined option inventory from location replicas",
            mapOf("productOptionCount" to productOptionTokens.size, "changedCount" to changedCount),
        )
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
    )
}
