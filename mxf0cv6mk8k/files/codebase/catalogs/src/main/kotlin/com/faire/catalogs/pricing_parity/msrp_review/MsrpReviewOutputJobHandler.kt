package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewResultWriter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Handler for [MsrpReviewOutputJob]: delegates writeback to [MsrpReviewResultWriter]. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOutputJobHandler @Inject internal constructor(
    private val msrpReviewResultWriter: MsrpReviewResultWriter,
) : JobHandler<MsrpReviewOutputJob> {
    override fun handle(job: MsrpReviewOutputJob): JobRun {
        msrpReviewResultWriter.writeBackReviewedAudit(job.auditToken)
        return JobRun.done()
    }
}
