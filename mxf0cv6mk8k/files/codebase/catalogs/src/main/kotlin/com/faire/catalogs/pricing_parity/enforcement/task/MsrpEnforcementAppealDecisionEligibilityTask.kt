package com.faire.catalogs.pricing_parity.enforcement.task
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpAppealDecisionEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealDecisionBrandsFetcher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementAppealDecisionEligibilityTask @Inject constructor(
    private val brandsFetcher: MsrpEnforcementAppealDecisionBrandsFetcher,
    private val jobPublisher: JobPublisher,
) : Task {

    override fun doWork() {
        val jobs = brandsFetcher.loadBrandTokens().map { brandToken ->
            SendMsrpAppealDecisionEmailJob(brandToken = brandToken)
        }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
