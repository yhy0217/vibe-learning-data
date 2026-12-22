package com.faire.shipments.guaranteed_dtf

import com.faire.common.TokenType.BRAND
import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantSeverity
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipping.guaranteed_dtf.jobs.UpfrontDtfBrandEligibilityIngestJob
import com.faire.shipping.guaranteed_dtf.service.GuaranteedDtfBrandEligibilityService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.DUTIES)

private const val CHUNK_SIZE = 100

@OperationalDoc(
    purpose = "Reads the weekly DS upfront DTF brand eligibility CSV from S3 and updates brand shipping " +
        "preferences whose defaultShippingFeesTerms differ, one transaction per chunk of brands. Published by " +
        "GuaranteedDtfBrandEligibilityTask.",
    failureImpact = "Brand defaultShippingFeesTerms are not refreshed from the latest DS eligibility file, so " +
        "brands keep last week's upfront DTF eligibility. An unreadable file or a failed chunk is retried; " +
        "re-running the job is safe because only brands whose terms differ are written.",
)
@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class UpfrontDtfBrandEligibilityIngestJobHandler @Inject constructor(
    private val eligibilityService: GuaranteedDtfBrandEligibilityService,
    private val env: Env,
    private val settings: Settings,
    invariantFactory: Invariant.Factory,
) : JobHandler<UpfrontDtfBrandEligibilityIngestJob> {
    private val invariant = invariantFactory.create(logger)

    override fun handle(job: UpfrontDtfBrandEligibilityIngestJob): JobRun {
        if (!settings.get(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK)) {
            return JobRun.skip("Upfront DTF brand eligibility ingestion is disabled")
        }

        val s3FileName = settings.get(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH)
        if (s3FileName.isNullOrEmpty()) {
            return JobRun.skip("Upfront DTF brand eligibility S3 file path is not configured")
        }

        val s3BucketName = S3Buckets.getDataScienceBucket(env)
        val eligibilityData = eligibilityService.readEligibilityData(s3BucketName, s3FileName)
            ?: return JobRun.retry("Unable to read eligibility file $s3BucketName/$s3FileName")

        val (brandRows, invalidRows) = eligibilityData.partition { it.brandToken.type() == BRAND }
        if (invalidRows.isNotEmpty()) {
            invariant.recordInvariantViolationWithKey(
                key = "guaranteed_dtf_eligibility_non_brand_token",
                message = "Skipping eligibility rows whose token is not a brand token",
                severity = InvariantSeverity.WARN,
                logMetadata = mapOf(
                    "skippedCount" to invalidRows.size,
                    "tokens" to invalidRows.map { it.brandToken.id },
                ),
            )
        }

        var changedCount = 0
        var failedChunkCount = 0
        for (chunk in brandRows.chunked(CHUNK_SIZE)) {
            eligibilityService.runCatching { updateBrandEligibility(chunk) }
                .onSuccess { changedCount += it }
                .onFailure { e ->
                    failedChunkCount++
                    invariant.recordInvariantViolationWithKey(
                        key = "upfront_dtf_eligibility_chunk_failed",
                        throwable = e,
                        logMetadata = mapOf("brandTokens" to chunk.map { it.brandToken.id }),
                    )
                }
        }

        logger.info(
            "Upfront DTF eligibility file processed: $changedCount brands changed, " +
                "${brandRows.size - changedCount} unchanged or failed, $failedChunkCount chunks failed",
        )
        if (failedChunkCount > 0) {
            return JobRun.retry("$failedChunkCount upfront DTF eligibility chunks failed")
        }
        return JobRun.done()
    }
}
