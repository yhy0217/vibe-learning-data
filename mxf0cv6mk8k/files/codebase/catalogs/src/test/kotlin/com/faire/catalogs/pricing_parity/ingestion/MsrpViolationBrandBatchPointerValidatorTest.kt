package com.faire.catalogs.pricing_parity.ingestion

import com.faire.catalogs.pricing_parity.ingestion.jobs.IngestMsrpViolationBrandBatchJob
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchPointer
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchPointerValidator
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchRejectReason
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val DATA_SCIENCE_BUCKET = "faire-us-east-1-test-datascience"
private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val RUN_ID = "$DAG_ID/20261016T013000"
private const val BRAND_TOKEN = "b_abc"
private const val S3_PREFIX = "brand_pricing/msrp_violations/$RUN_ID/$BRAND_TOKEN/"

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationBrandBatchPointerValidatorTest {

    @Test
    fun `accepts a pointer to the brand's folder for the run and returns its dag id and run time`() {
        val result = MsrpViolationBrandBatchPointerValidator.validate(job(), DATA_SCIENCE_BUCKET)

        assertThat(result).isEqualTo(
            MsrpViolationBrandBatchPointer.Accepted(dagId = DAG_ID, runAt = DateTime.parse("2026-10-16T01:30:00Z")),
        )
    }

    @Test
    fun `rejects a bucket other than the data science bucket`() {
        val result = MsrpViolationBrandBatchPointerValidator.validate(
            job(s3Bucket = "faire-us-east-1-test-temp-engineering"),
            DATA_SCIENCE_BUCKET,
        )

        assertThat(result).isEqualTo(rejected(MsrpViolationBrandBatchRejectReason.UNEXPECTED_BUCKET))
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 2])
    fun `rejects an unknown schema version`(schemaVersion: Int) {
        val result = MsrpViolationBrandBatchPointerValidator.validate(
            job(schemaVersion = schemaVersion),
            DATA_SCIENCE_BUCKET,
        )

        assertThat(result).isEqualTo(rejected(MsrpViolationBrandBatchRejectReason.UNSUPPORTED_SCHEMA_VERSION))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "20261016T013000",
            "$DAG_ID/",
            "/20261016T013000",
            "$DAG_ID/2026-10-16",
            "$DAG_ID/20261016T013000/extra",
        ],
    )
    fun `rejects a run id that is not dag id and ts_nodash`(runId: String) {
        val result = MsrpViolationBrandBatchPointerValidator.validate(
            job(runId = runId, s3Prefix = "brand_pricing/msrp_violations/$runId/$BRAND_TOKEN/"),
            DATA_SCIENCE_BUCKET,
        )

        assertThat(result).isEqualTo(rejected(MsrpViolationBrandBatchRejectReason.MALFORMED_RUN_ID))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "brand_pricing/other/$RUN_ID/$BRAND_TOKEN/",
            "brand_pricing/msrp_violations/",
            "brand_pricing/msrp_violations/$RUN_ID/",
            "brand_pricing/msrp_violations/$RUN_ID/b_other/",
            "brand_pricing/msrp_violations/$DAG_ID/20261015T013000/$BRAND_TOKEN/",
            "brand_pricing/msrp_violations/$RUN_ID/$BRAND_TOKEN",
        ],
    )
    fun `rejects a prefix that is not the brand's folder for the run`(s3Prefix: String) {
        val result = MsrpViolationBrandBatchPointerValidator.validate(
            job(s3Prefix = s3Prefix),
            DATA_SCIENCE_BUCKET,
        )

        assertThat(result).isEqualTo(rejected(MsrpViolationBrandBatchRejectReason.UNEXPECTED_PREFIX))
    }

    @Test
    fun `rejects a blank brand token`() {
        val result = MsrpViolationBrandBatchPointerValidator.validate(
            job(brandToken = "", s3Prefix = "brand_pricing/msrp_violations/$RUN_ID//"),
            DATA_SCIENCE_BUCKET,
        )

        assertThat(result).isEqualTo(rejected(MsrpViolationBrandBatchRejectReason.UNEXPECTED_PREFIX))
    }

    private fun rejected(
        reason: MsrpViolationBrandBatchRejectReason,
    ): MsrpViolationBrandBatchPointer.Rejected = MsrpViolationBrandBatchPointer.Rejected(reason)

    private fun job(
        runId: String = RUN_ID,
        brandToken: String = BRAND_TOKEN,
        schemaVersion: Int = 1,
        s3Bucket: String = DATA_SCIENCE_BUCKET,
        s3Prefix: String = S3_PREFIX,
    ): IngestMsrpViolationBrandBatchJob = IngestMsrpViolationBrandBatchJob(
        runId = runId,
        brandToken = brandToken,
        schemaVersion = schemaVersion,
        s3Bucket = s3Bucket,
        s3Prefix = s3Prefix,
        issueCount = 1,
    )
}
