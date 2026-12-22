package com.faire.catalogs.pricing_parity.enforcement.task
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrandsFetcher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementOutreachEligibilityTask @Inject constructor(
    private val brandsFetcher: MsrpEnforcementOutreachBrandsFetcher,
    private val jobPublisher: JobPublisher,
) : Task {

    override fun doWork() {
        val jobs = brandsFetcher.loadBrandTokens().map { brandToken ->
            SendMsrpEnforcementEmailJob(brandToken = brandToken, emailType = OUTREACH)
        }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
