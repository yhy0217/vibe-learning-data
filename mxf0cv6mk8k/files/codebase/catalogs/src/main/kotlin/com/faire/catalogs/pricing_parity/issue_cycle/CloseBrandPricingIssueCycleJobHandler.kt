package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.pricing_parity.issue_cycle.jobs.CloseBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CloseBrandPricingIssueCycleJobHandler @Inject constructor(
    private val brandPricingIssuesCycleService: BrandPricingIssuesCycleService,
    private val settings: Settings,
) : JobHandler<CloseBrandPricingIssueCycleJob> {
    override fun handle(job: CloseBrandPricingIssueCycleJob): JobRun {
        brandPricingIssuesCycleService.closeBatchCycle(
            cycleToken = job.cycleToken,
            mode = settings.get(BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE),
        )
        return JobRun.done()
    }
}
