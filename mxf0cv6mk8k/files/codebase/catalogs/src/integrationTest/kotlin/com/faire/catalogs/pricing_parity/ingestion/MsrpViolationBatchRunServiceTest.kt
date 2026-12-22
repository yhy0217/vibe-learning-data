package com.faire.catalogs.pricing_parity.ingestion

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchReadFailureReason
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.queries.BrandMsrpViolationBatchRunQueries
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBatchRunService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.ENABLE_MSRP_BATCH_RUN_HISTORY_261215
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val MSRP_DAG_ID = "mq_mispricing_targeting_policy"
private const val AMAZON_DAG_ID = "mq_amazon_targeting_policy"
private val RUN_AT = DateTime.parse("2026-10-16T00:00:00.000Z")
private val PROCESSED = MsrpBatchRunOutcome.Processed(mapOf("PriceNotAViolation" to 1), mapOf(), cycleToken = null)
private val READ_FAILED = MsrpBatchRunOutcome.ReadFailed(MsrpBatchReadFailureReason.FILE_READ_FAILED)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationBatchRunServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: MsrpViolationBatchRunService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `findLatest returns null before any run is recorded`() {
        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isNull()
    }

    @Test
    fun `record stores the run for the brand and DAG`() {
        val run = batchRun(RUN_AT)

        service.record(brandToken, MSRP_DAG_ID, run, PROCESSED)

        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(run)
        assertThat(service.findLatest(brandToken, AMAZON_DAG_ID)).isNull()
        assertThat(service.findLatest(Token.generate<BRAND>(), MSRP_DAG_ID)).isNull()
    }

    @Test
    fun `history keeps earlier outcomes and ignores failed reads when ordering runs`() {
        val run = batchRun(RUN_AT)
        val newerRun = batchRun(RUN_AT.plusDays(1))
        service.record(brandToken, MSRP_DAG_ID, run, PROCESSED)
        service.record(brandToken, MSRP_DAG_ID, newerRun.copy(createdCount = 0), READ_FAILED)

        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(run)

        service.record(brandToken, MSRP_DAG_ID, newerRun, PROCESSED)
        service.record(brandToken, MSRP_DAG_ID, run.copy(createdCount = 0), READ_FAILED)
        service.record(brandToken, MSRP_DAG_ID, run.copy(createdCount = 99), PROCESSED)
        assertThat(recordedRun(run.runId)).isEqualTo(run)
        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(newerRun)
    }

    @Test
    fun `before rollout only the latest successful run is stored`() {
        settingsMutator.writeSingleValue(ENABLE_MSRP_BATCH_RUN_HISTORY_261215, false)
        val run = batchRun(RUN_AT)
        val newerRun = batchRun(RUN_AT.plusDays(1))
        service.record(brandToken, MSRP_DAG_ID, run, PROCESSED)
        service.record(brandToken, MSRP_DAG_ID, newerRun.copy(createdCount = 0), READ_FAILED)
        assertThat(recordedRun(newerRun.runId)).isNull()

        service.record(brandToken, MSRP_DAG_ID, newerRun, PROCESSED)
        service.record(brandToken, MSRP_DAG_ID, run, PROCESSED)
        assertThat(recordedRun(run.runId)).isNull()
        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(newerRun)
    }

    @Test
    fun `disabling history preserves audited runs and still accepts an outstanding retry`() {
        settingsMutator.writeSingleValue(ENABLE_MSRP_BATCH_RUN_HISTORY_261215, false)
        val legacy = batchRun(RUN_AT.minusDays(1))
        service.record(brandToken, MSRP_DAG_ID, legacy, PROCESSED)
        settingsMutator.writeSingleValue(ENABLE_MSRP_BATCH_RUN_HISTORY_261215, true)
        val run = batchRun(RUN_AT)
        val retry = batchRun(RUN_AT.plusDays(1))
        service.record(brandToken, MSRP_DAG_ID, run, PROCESSED)
        service.record(brandToken, MSRP_DAG_ID, retry.copy(createdCount = 0), READ_FAILED)
        settingsMutator.writeSingleValue(ENABLE_MSRP_BATCH_RUN_HISTORY_261215, false)

        service.record(brandToken, MSRP_DAG_ID, retry, PROCESSED)
        val next = batchRun(RUN_AT.plusDays(2))
        service.record(brandToken, MSRP_DAG_ID, next, PROCESSED)

        assertThat(recordedRun(legacy.runId)).isNull()
        assertThat(recordedRun(run.runId)).isEqualTo(run)
        assertThat(recordedRun(retry.runId)).isEqualTo(retry)
        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(next)
    }

    @Test
    fun `record keeps each DAG's run separately`() {
        val msrpRun = batchRun(RUN_AT)
        val amazonRun = batchRun(RUN_AT.minusDays(3))

        service.record(brandToken, MSRP_DAG_ID, msrpRun, PROCESSED)
        service.record(brandToken, AMAZON_DAG_ID, amazonRun, PROCESSED)

        assertThat(service.findLatest(brandToken, MSRP_DAG_ID)).isEqualTo(msrpRun)
        assertThat(service.findLatest(brandToken, AMAZON_DAG_ID)).isEqualTo(amazonRun)
    }

    private fun recordedRun(runId: String): MsrpViolationBatchRun? = transactor.callPrimaryReadOnly { session ->
        BrandMsrpViolationBatchRunQueries.singleOrNullByRun(session, brandToken, MSRP_DAG_ID, runId)?.toRun()
    }

    private fun batchRun(runAt: DateTime): MsrpViolationBatchRun = MsrpViolationBatchRun(
        runId = "$MSRP_DAG_ID/${runAt.toString("yyyyMMdd'T'HHmmss")}",
        runAt = runAt,
        ingestedAt = runAt.plusMinutes(30).plusMillis(123),
        issueCount = 3,
        createdCount = 2,
    )
}
