package com.faire.shipping.pallet_brand_eligibility.ingest

import com.faire.common.TokenType.BRAND
import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipping.pallet_shipping.service.brand_eligibility.PalletShippingBrandEligibilityIngestService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val CHUNK_SIZE = 100
private const val MAX_SAMPLE_TOKENS = 5

@OperationalDoc(
    purpose = "Reads the weekly DS pallet brand eligibility CSV from S3 and upserts dag_eligible on " +
        "pallet_shipping_brand_eligibilities for the brands in the file, one transaction per chunk of brands. " +
        "Published by PalletShippingBrandEligibilityTask.",
    failureImpact = "dag_eligible is not refreshed from the latest DS file, so brands keep last week's DAG " +
        "eligibility. An unreadable file or a failed chunk is retried; re-running is safe because only rows whose " +
        "value differs are written. Brands missing from the file are left untouched.",
)
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityIngestJobHandler @Inject constructor(
    private val ingestService: PalletShippingBrandEligibilityIngestService,
    private val env: Env,
    private val settings: Settings,
) : JobHandler<PalletShippingBrandEligibilityIngestJob> {
    override fun handle(job: PalletShippingBrandEligibilityIngestJob): JobRun {
        if (!settings.get(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK)) {
            return JobRun.skip("Pallet brand eligibility ingestion is disabled")
        }

        val s3FileName = settings.get(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH)
        if (s3FileName.isNullOrEmpty()) {
            return JobRun.skip("Pallet brand eligibility S3 file path is not configured")
        }

        val s3BucketName = S3Buckets.getDataScienceBucket(env)
        val eligibilityData = ingestService.readEligibilityData(s3BucketName, s3FileName)
            ?: return JobRun.retry("Unable to read eligibility file $s3BucketName/$s3FileName")

        val (brandRows, invalidRows) = eligibilityData.partition { it.brandToken.type() == BRAND }
        if (invalidRows.isNotEmpty()) {
            logger.warn(
                "Skipping eligibility rows whose token is not a brand token",
                CustomLogDetails.metadata(
                    "skippedCount" to invalidRows.size,
                    "sampleTokens" to invalidRows.take(MAX_SAMPLE_TOKENS).map { it.brandToken.id },
                ),
            )
        }

        var changedCount = 0
        var failedChunkCount = 0
        for (chunk in brandRows.chunked(CHUNK_SIZE)) {
            ingestService.runCatching { upsertDagEligibility(chunk) }
                .onSuccess { changedCount += it }
                .onFailure { e ->
                    failedChunkCount++
                    logger.warn(
                        e,
                        "Failed to upsert pallet brand eligibility chunk",
                        CustomLogDetails.metadata("chunkSize" to chunk.size),
                    )
                }
        }

        logger.info(
            "Pallet brand eligibility file processed",
            CustomLogDetails.metadata(
                "rowCount" to brandRows.size,
                "changedCount" to changedCount,
                "failedChunkCount" to failedChunkCount,
            ),
        )
        if (failedChunkCount > 0) {
            return JobRun.retry("$failedChunkCount pallet brand eligibility chunks failed")
        }
        return JobRun.done()
    }
}
