package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.pricing_parity.issue_cycle.jobs.RefreshBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RefreshBrandPricingIssueCycleJobHandler @Inject constructor(
    private val brandPricingIssuesCycleService: BrandPricingIssuesCycleService,
) : JobHandler<RefreshBrandPricingIssueCycleJob> {
    override fun handle(job: RefreshBrandPricingIssueCycleJob): JobRun {
        brandPricingIssuesCycleService.refreshCycle(job.brandToken)
        return JobRun.done()
    }
}
