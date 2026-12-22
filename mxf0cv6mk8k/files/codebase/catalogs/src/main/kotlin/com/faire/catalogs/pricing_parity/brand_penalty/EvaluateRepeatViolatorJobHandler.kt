package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.catalogs.pricing_parity.brand_penalty.jobs.EvaluateRepeatViolatorJob
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorEvaluator
import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_PENALTY_ENABLED_261201
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Runs after a pricing issue cycle closes. Reads the brand's cycle history from the primary, so the cycle that
 * was just closed is counted, and applies a repeat-violator penalty when [RepeatViolatorEvaluator] says the brand
 * qualifies. [BrandPenaltyApplier] throws on RPC failures, so the job is retried and then dead-lettered.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class EvaluateRepeatViolatorJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val cycleService: BrandPricingIssuesCycleService,
    private val evaluator: RepeatViolatorEvaluator,
    private val applier: BrandPenaltyApplier,
) : JobHandler<EvaluateRepeatViolatorJob> {
    override fun handle(job: EvaluateRepeatViolatorJob): JobRun {
        if (!settings.get(job.brandToken, REPEAT_VIOLATOR_PENALTY_ENABLED_261201)) {
            return JobRun.skip("Repeat-violator penalties are off for brand ${job.brandToken}")
        }
        val history = transactor.callPrimaryReadOnly { session -> cycleService.getHistory(session, job.brandToken) }
        val verdict = evaluator.evaluate(history, clock.currentDateTime())
            ?: return JobRun.done("Brand ${job.brandToken} is not a repeat violator")
        applier.apply(job.brandToken, verdict.programs, verdict.countedCycles)
        return JobRun.done()
    }
}
