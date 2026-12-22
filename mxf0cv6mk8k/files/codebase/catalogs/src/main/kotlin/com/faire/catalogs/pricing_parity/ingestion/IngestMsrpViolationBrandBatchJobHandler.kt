package com.faire.catalogs.pricing_parity.ingestion

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchReadFailureReason
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunOutcome
import com.faire.catalogs.pricing_parity.ingestion.jobs.IngestMsrpViolationBrandBatchJob
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBatchRunService
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatch
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchPointer
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchPointerValidator
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchReader
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchRejectReason
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueBatchSummary
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_VIOLATION_BRAND_BATCH_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.settings.Settings
import com.google.gson.JsonParseException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class IngestMsrpViolationBrandBatchJobHandler @Inject constructor(
    private val env: Env,
    private val clock: Clock,
    private val settings: Settings,
    private val batchReader: MsrpViolationBrandBatchReader,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val cycleService: BrandPricingIssuesCycleService,
    private val batchRunService: MsrpViolationBatchRunService,
) : JobHandler<IngestMsrpViolationBrandBatchJob> {

    override fun handle(job: IngestMsrpViolationBrandBatchJob): JobRun {
        val mode = settings.get(MSRP_VIOLATION_BRAND_BATCH_MODE)
        val jobMetadata = mapOf(
            "runId" to job.runId,
            "brandToken" to job.brandToken,
            "schemaVersion" to job.schemaVersion,
            "s3Bucket" to job.s3Bucket,
            "s3Prefix" to job.s3Prefix,
            "issueCount" to job.issueCount,
            "mode" to mode,
        )
        return when (mode) {
            MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_UNKNOWN,
            MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_OFF,
            -> {
                logger.info("msrp_brand_batch_mode_off", CustomLogDetails.metadata(jobMetadata))
                JobRun.done()
            }
            MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW,
            MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON,
            -> process(job, mode, jobMetadata)
        }
    }

    private fun process(
        job: IngestMsrpViolationBrandBatchJob,
        mode: MsrpViolationBrandBatchMode,
        jobMetadata: Map<String, Any>,
    ): JobRun {
        val startedAtMillis = clock.currentTimeMillis()
        val pointer = when (
            val validation = MsrpViolationBrandBatchPointerValidator.validate(job, S3Buckets.getDataScienceBucket(env))
        ) {
            is MsrpViolationBrandBatchPointer.Rejected -> {
                logger.warn(
                    "msrp_brand_batch_rejected",
                    CustomLogDetails.metadata(jobMetadata + ("reason" to validation.reason)),
                )
                return JobRun.skip("Rejected MSRP violation brand batch: ${validation.reason}")
            }
            is MsrpViolationBrandBatchPointer.Accepted -> validation
        }
        val metadata = jobMetadata + ("dagId" to pointer.dagId)
        val brandToken = job.brandToken.toToken<BRAND>()
        val ingesting = mode == MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON

        fun recordWithoutIngestion(outcome: MsrpBatchRunOutcome) {
            if (ingesting) {
                batchRunService.record(brandToken, pointer.dagId, job.toRun(pointer.runAt, createdCount = 0), outcome)
            }
        }

        val latestRun = batchRunService.findLatest(brandToken, pointer.dagId)
        if (latestRun != null && !pointer.runAt.isAfter(latestRun.runAt)) {
            if (job.runId != latestRun.runId) {
                recordWithoutIngestion(MsrpBatchRunOutcome.Superseded)
            }
            logger.info(
                "msrp_brand_batch_already_processed",
                CustomLogDetails.metadata(metadata + ("latestRunId" to latestRun.runId)),
            )
            return JobRun.skip("MSRP violation brand batch ${job.runId} is not newer than ${latestRun.runId}")
        }

        val batch = try {
            batchReader.read(job.s3Bucket, job.s3Prefix)
        } catch (e: Exception) {
            val reason = when (e) {
                is JsonParseException -> MsrpBatchReadFailureReason.MALFORMED_JSON
                else -> MsrpBatchReadFailureReason.READ_EXCEPTION
            }
            try {
                recordWithoutIngestion(MsrpBatchRunOutcome.ReadFailed(reason))
            } catch (recordingError: Exception) {
                e.addSuppressed(recordingError)
            }
            throw e
        }
        if (batch == null) {
            recordWithoutIngestion(MsrpBatchRunOutcome.ReadFailed(MsrpBatchReadFailureReason.FILE_READ_FAILED))
            logger.warn("msrp_brand_batch_read_failed", CustomLogDetails.metadata(metadata))
            return JobRun.retry("Failed to read MSRP violation brand batch ${job.s3Prefix}")
        }
        if (batch.rowCount != job.issueCount) {
            recordWithoutIngestion(MsrpBatchRunOutcome.ReadFailed(MsrpBatchReadFailureReason.ROW_COUNT_MISMATCH))
            logger.warn(
                "msrp_brand_batch_row_count_mismatch",
                CustomLogDetails.metadata(metadata + ("rowCount" to batch.rowCount)),
            )
            return JobRun.retry("Read ${batch.rowCount} rows from ${job.s3Prefix} but expected ${job.issueCount}")
        }
        val foreignBrandCount = batch.issues.count { it.brandToken != brandToken }
        if (foreignBrandCount > 0) {
            recordWithoutIngestion(MsrpBatchRunOutcome.ReadFailed(MsrpBatchReadFailureReason.ISSUES_FOR_OTHER_BRANDS))
            logger.warn(
                "msrp_brand_batch_rejected",
                CustomLogDetails.metadata(
                    metadata + mapOf(
                        "reason" to MsrpViolationBrandBatchRejectReason.ISSUES_FOR_OTHER_BRANDS,
                        "foreignBrandCount" to foreignBrandCount,
                    ),
                ),
            )
            return JobRun.skip("MSRP violation brand batch ${job.s3Prefix} has issues for other brands")
        }

        val processed = if (ingesting) {
            ingest(job, brandToken, pointer, batch)
        } else {
            plan(brandToken, batch.issues)
        }
        logger.info(
            "msrp_brand_batch_processed",
            CustomLogDetails.metadata(
                metadata + mapOf(
                    "parsedCount" to batch.issues.size,
                    "parseSkippedCountByReason" to batch.parseSkippedCountByReason,
                    "createdCount" to processed.summary.createdCount,
                    "skippedCountByReason" to processed.summary.skippedCountByReason,
                    "cycleToken" to (processed.cycleToken?.id ?: "null"),
                    "durationMs" to clock.currentTimeMillis() - startedAtMillis,
                ),
            ),
        )
        return JobRun.done()
    }

    private fun plan(
        brandToken: Token<BRAND>,
        issues: List<MsrpMispricingIssue>,
    ): ProcessedBrandBatch = ProcessedBrandBatch(
        summary = MsrpMispricingIssueBatchSummary.from(msrpMispricingIssueService.planBrandBatch(brandToken, issues)),
        cycleToken = null,
    )

    private fun ingest(
        job: IngestMsrpViolationBrandBatchJob,
        brandToken: Token<BRAND>,
        pointer: MsrpViolationBrandBatchPointer.Accepted,
        batch: MsrpViolationBrandBatch,
    ): ProcessedBrandBatch {
        val ingestion = msrpMispricingIssueService.ingestBrandBatch(brandToken, job.runId, batch.issues)
        val run = job.toRun(pointer.runAt, ingestion.summary.createdCount)
        val cycleToken = cycleService.openCycleForBatch(
            brandToken = brandToken,
            createdIssues = ingestion.openIssues,
            dagId = pointer.dagId,
            run = run,
        )
        batchRunService.record(
            brandToken,
            pointer.dagId,
            run,
            MsrpBatchRunOutcome.Processed(
                skippedCountByReason = ingestion.summary.skippedCountByReason,
                parseSkippedCountByReason = batch.parseSkippedCountByReason.mapKeys { it.key.name },
                cycleToken = cycleToken,
            ),
        )
        return ProcessedBrandBatch(summary = ingestion.summary, cycleToken = cycleToken)
    }

    private fun IngestMsrpViolationBrandBatchJob.toRun(
        runAt: DateTime,
        createdCount: Int,
    ): MsrpViolationBatchRun = MsrpViolationBatchRun(
        runId = runId,
        runAt = runAt,
        ingestedAt = clock.currentDateTime(),
        issueCount = issueCount,
        createdCount = createdCount,
    )
}

private data class ProcessedBrandBatch(
    val summary: MsrpMispricingIssueBatchSummary,
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
)
