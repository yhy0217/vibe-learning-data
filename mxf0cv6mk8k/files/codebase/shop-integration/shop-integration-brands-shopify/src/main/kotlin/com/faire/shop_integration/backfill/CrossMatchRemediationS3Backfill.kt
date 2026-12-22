package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.shop_integration.backfill.CrossMatchRemediationBackfill.RemediationItemConfig
import com.google.gson.Gson
import com.google.gson.JsonParseException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)

private val gson = Gson()

/**
 * S3 variant of [CrossMatchRemediationBackfill] for runs too large to pass inline. Reads one
 * [RemediationItemConfig] JSON object per line. A line's own posLinkToken or brandLinkToken
 * replaces [Params.posLinkToken] for that line, so one file can span several brand links. Lines
 * that fail to parse or resolve are logged and skipped.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
@NotifyAfter("2026-11-06")
internal class CrossMatchRemediationS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val crossMatchRemediator: CrossMatchRemediator,
) : S3DatasourceBackfill<String, CrossMatchRemediationS3Backfill.Params>() {

    data class Params(
        @Description(
            "Name of the file in the temp engineering S3 bucket. Each line is one remediation item JSON object, " +
                "in the same format as CrossMatchRemediationBackfill's remediationItemsJson entries.",
        )
        val fileName: String,
        @Description(
            "Default POS link token for lines that specify neither posLinkToken nor brandLinkToken. " +
                "When omitted, every line must specify one of them.",
        )
        val posLinkToken: String? = null,
        @Description("When true, soft-delete stale Faire products after verification passes.")
        val commitDeletes: Boolean = false,
    )

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Params>): String = S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Params>): String = config.parameters.fileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Params>) {
        val resolvedItems = records
            .filter { it.isNotBlank() }
            .mapNotNull { resolveLine(it, config.parameters.posLinkToken) }
        val duplicatePosProductIds = resolvedItems.groupingBy { it.posProductId }.eachCount().filterValues { it > 1 }.keys
        if (duplicatePosProductIds.isNotEmpty()) {
            logger.warn(
                "Skipping remediation items: multiple lines in the same batch target the same POS product",
                mapOf("posProductIds" to duplicatePosProductIds),
            )
        }
        crossMatchRemediator.processItems(
            items = resolvedItems.filter { it.posProductId !in duplicatePosProductIds },
            dryRun = config.dryRun,
            commitDeletes = config.parameters.commitDeletes,
        )
    }

    private fun resolveLine(line: String, defaultPosLinkToken: String?): ResolvedRemediationItem? {
        val itemConfig = try {
            gson.fromJson(line, RemediationItemConfig::class.java)
        } catch (e: JsonParseException) {
            logger.warn(throwable = e, message = "Skipping unparseable remediation line", metadata = mapOf("line" to line))
            return null
        }
        val lineSpecifiesLink = itemConfig.posLinkToken != null || itemConfig.brandLinkToken != null
        return try {
            transactor.callPrimaryReadOnly { session ->
                crossMatchRemediator.resolveItemConfig(
                    session = session,
                    runLevelPosLinkToken = if (lineSpecifiesLink) null else defaultPosLinkToken,
                    config = itemConfig,
                )
            }
        } catch (e: RuntimeException) {
            logger.warn(throwable = e, message = "Skipping unresolvable remediation line", metadata = mapOf("line" to line))
            null
        }
    }
}
