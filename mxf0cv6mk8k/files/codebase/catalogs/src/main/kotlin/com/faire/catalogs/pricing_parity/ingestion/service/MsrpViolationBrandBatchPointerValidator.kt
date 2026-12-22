package com.faire.catalogs.pricing_parity.ingestion.service

import com.faire.catalogs.pricing_parity.ingestion.jobs.IngestMsrpViolationBrandBatchJob
import org.joda.time.DateTime
import org.joda.time.format.DateTimeFormat
import org.joda.time.format.DateTimeFormatter

private const val MSRP_VIOLATIONS_S3_PREFIX = "brand_pricing/msrp_violations/"
private const val RUN_ID_DELIMITER = "/"
private val SUPPORTED_SCHEMA_VERSIONS = setOf(1)
private val TS_NODASH_FORMATTER: DateTimeFormatter = DateTimeFormat.forPattern("yyyyMMdd'T'HHmmss").withZoneUTC()

internal enum class MsrpViolationBrandBatchRejectReason {
    UNEXPECTED_BUCKET,
    UNSUPPORTED_SCHEMA_VERSION,
    MALFORMED_RUN_ID,
    UNEXPECTED_PREFIX,
    ISSUES_FOR_OTHER_BRANDS,
}

internal sealed interface MsrpViolationBrandBatchPointer {
    data class Accepted(val dagId: String, val runAt: DateTime) : MsrpViolationBrandBatchPointer
    data class Rejected(val reason: MsrpViolationBrandBatchRejectReason) : MsrpViolationBrandBatchPointer
}

internal object MsrpViolationBrandBatchPointerValidator {
    fun validate(
        job: IngestMsrpViolationBrandBatchJob,
        dataScienceBucket: String,
    ): MsrpViolationBrandBatchPointer {
        fun reject(
            reason: MsrpViolationBrandBatchRejectReason,
        ): MsrpViolationBrandBatchPointer.Rejected = MsrpViolationBrandBatchPointer.Rejected(reason)

        if (job.s3Bucket != dataScienceBucket) {
            return reject(MsrpViolationBrandBatchRejectReason.UNEXPECTED_BUCKET)
        }
        if (job.schemaVersion !in SUPPORTED_SCHEMA_VERSIONS) {
            return reject(MsrpViolationBrandBatchRejectReason.UNSUPPORTED_SCHEMA_VERSION)
        }
        val runIdParts = job.runId.split(RUN_ID_DELIMITER)
        if (runIdParts.size != 2 || runIdParts.any { it.isBlank() }) {
            return reject(MsrpViolationBrandBatchRejectReason.MALFORMED_RUN_ID)
        }
        val runAt = runCatching { TS_NODASH_FORMATTER.parseDateTime(runIdParts[1]) }.getOrNull()
            ?: return reject(MsrpViolationBrandBatchRejectReason.MALFORMED_RUN_ID)
        if (job.brandToken.isBlank() || job.s3Prefix != expectedPrefix(job)) {
            return reject(MsrpViolationBrandBatchRejectReason.UNEXPECTED_PREFIX)
        }
        return MsrpViolationBrandBatchPointer.Accepted(dagId = runIdParts[0], runAt = runAt)
    }

    private fun expectedPrefix(job: IngestMsrpViolationBrandBatchJob): String =
        "$MSRP_VIOLATIONS_S3_PREFIX${job.runId}/${job.brandToken}/"
}
