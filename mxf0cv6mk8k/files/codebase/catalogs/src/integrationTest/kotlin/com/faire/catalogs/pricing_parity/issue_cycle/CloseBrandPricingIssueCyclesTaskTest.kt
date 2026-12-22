package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.CloseBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.task.CloseBrandPricingIssueCyclesTask
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val DAG_ID = "mq_mispricing_targeting_policy"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CloseBrandPricingIssueCyclesTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: CloseBrandPricingIssueCyclesTask

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `enqueues a close job only for open cycles with an open-cycle block`() {
        settingsMutator.writeSingleValue(
            BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE,
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON,
        )
        val openBatchCycleToken = createCycle(program = MSRP_ENFORCEMENT, hasOpenCycleBlock = true)
        val openWspCycleToken = createCycle(program = WSP_ENFORCEMENT, hasOpenCycleBlock = true)
        createCycle(program = MSRP_ENFORCEMENT, hasOpenCycleBlock = false)
        createCycle(program = WSP_ENFORCEMENT, hasOpenCycleBlock = false)
        createCycle(program = MSRP_ENFORCEMENT, hasOpenCycleBlock = true, closedAt = clock.currentDateTime())

        task.doWork()

        assertThat(jobPublisher.publishedJobs<CloseBrandPricingIssueCycleJob>()).containsExactlyInAnyOrder(
            CloseBrandPricingIssueCycleJob(cycleToken = openBatchCycleToken),
            CloseBrandPricingIssueCycleJob(cycleToken = openWspCycleToken),
        )
    }

    @Test
    fun `enqueues close jobs in shadow mode`() {
        settingsMutator.writeSingleValue(
            BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE,
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW,
        )
        val openBatchCycleToken = createCycle(program = MSRP_ENFORCEMENT, hasOpenCycleBlock = true)

        task.doWork()

        assertThat(jobPublisher.publishedJobs<CloseBrandPricingIssueCycleJob>())
            .containsExactly(CloseBrandPricingIssueCycleJob(cycleToken = openBatchCycleToken))
    }

    @Test
    fun `enqueues nothing when off`() {
        createCycle(program = MSRP_ENFORCEMENT, hasOpenCycleBlock = true)

        task.doWork()

        assertThat(jobPublisher.publishedJobs<CloseBrandPricingIssueCycleJob>()).isEmpty()
    }

    private fun createCycle(
        program: PricingProgram,
        hasOpenCycleBlock: Boolean,
        closedAt: DateTime? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        val now = clock.currentDateTime()
        val batchRuns = if (program == MSRP_ENFORCEMENT && hasOpenCycleBlock) {
            mapOf(
                DAG_ID to MsrpViolationBatchRun(
                    runId = "$DAG_ID/${now.millis}",
                    runAt = now,
                    ingestedAt = now,
                    issueCount = 1,
                    createdCount = 1,
                ),
            )
        } else {
            mapOf()
        }
        return transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = Token.generate<BRAND>(),
                program = program,
                windowStart = now.minusDays(1),
                computedAt = now,
                windowEnd = closedAt,
                closeReason = closedAt?.let { BrandPricingIssueCycleCloseReason.NO_VIOLATIONS },
                metadata = BrandPricingIssueCycleMetadata(
                    msrpViolationBatchRunsByDagId = batchRuns,
                    cooldownBlockExpiresAt = now.plusDays(14).takeIf { hasOpenCycleBlock },
                ),
            ).token
        }
    }
}
