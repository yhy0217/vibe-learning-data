package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.IncidentUnlistedProductRow
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.ParseResult
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsCsvReader.RowRejectionReason
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

/**
 * Fans the CG-4808 remediation file out into one [RepublishIncidentUnlistedProductJob] per product.
 *
 * The object key is a Backfila parameter rather than a compiled-in constant (which is what `S3FileLinesBackfill`
 * would force) so the run can be repointed at a re-verified file without a deploy — the input was assembled
 * during an active incident and was expected to be revised.
 *
 * All judgement lives in the job handler; this class only parses, de-duplicates, and publishes.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@NotifyAfter("2026-09-30")
internal class RepublishIncidentUnlistedProductsS3Backfill @Inject constructor(
    private val env: Env,
    private val jobPublisher: JobPublisher,
) : S3DatasourceBackfill<String, RepublishIncidentUnlistedProductsS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val rowsByProductToken = linkedMapOf<Token<PRODUCT>, IncidentUnlistedProductRow>()
        val rejectionCounts = mutableMapOf<RowRejectionReason, Int>()
        var duplicateCount = 0

        for (record in records) {
            if (record.isBlank() || RepublishIncidentUnlistedProductsCsvReader.isHeaderLine(record)) continue
            when (val parseResult = RepublishIncidentUnlistedProductsCsvReader.parseRow(record)) {
                is ParseResult.Rejected -> rejectionCounts.merge(parseResult.reason, 1, Int::plus)
                is ParseResult.Parsed -> {
                    val row = parseResult.row
                    if (rowsByProductToken.putIfAbsent(row.productToken, row) != null) duplicateCount++
                }
            }
        }

        logBatchSummary(
            recordCount = records.size,
            publishableCount = rowsByProductToken.size,
            duplicateCount = duplicateCount,
            rejectionCounts = rejectionCounts,
            dryRun = config.dryRun,
        )

        if (config.dryRun || rowsByProductToken.isEmpty()) return

        jobPublisher.publishInBatch(
            rowsByProductToken.values.map { row ->
                RepublishIncidentUnlistedProductJob(
                    posLinkToken = row.posLinkToken,
                    productToken = row.productToken,
                    posProductId = row.posProductId,
                )
            },
        )
    }

    /**
     * Reports the batch's parse outcome in one line, with each rejection reason as its own field so the mix
     * can be aggregated. Logging per row would emit tens of thousands of unsampled lines over the full file,
     * which buries the counts that actually decide whether to open the throttle.
     */
    private fun logBatchSummary(
        recordCount: Int,
        publishableCount: Int,
        duplicateCount: Int,
        rejectionCounts: Map<RowRejectionReason, Int>,
        dryRun: Boolean,
    ) {
        logger.info(
            "RepublishIncidentUnlistedProductsS3Backfill: parsed batch",
            CustomLogDetails.metadata(
                buildMap<String, Any> {
                    put("dryRun", dryRun)
                    put("recordCount", recordCount)
                    put("publishableCount", publishableCount)
                    put("duplicateProductTokenCount", duplicateCount)
                    put("rejectedRowCount", rejectionCounts.values.sum())
                    for (reason in RowRejectionReason.entries) {
                        put("rejectedRows.${reason.name}", rejectionCounts[reason] ?: 0)
                    }
                },
            ),
        )
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering bucket")
        val csvFileName: String,
    )
}
