package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementService
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementJobHandler @Inject internal constructor(
    private val advancementService: MsrpAuditAdvancementService,
) : JobHandler<MsrpAuditAdvancementJob> {
    override fun handle(job: MsrpAuditAdvancementJob): JobRun {
        advancementService.processAudit(job.auditToken)
        return JobRun.done()
    }
}
