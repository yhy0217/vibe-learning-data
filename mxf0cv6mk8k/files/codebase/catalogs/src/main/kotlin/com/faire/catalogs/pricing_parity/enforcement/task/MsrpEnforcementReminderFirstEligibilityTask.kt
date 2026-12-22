package com.faire.catalogs.pricing_parity.enforcement.task
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.REMINDER_FIRST
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrandsFetcher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Daily job: resolves brands due for the first MSRP enforcement reminder, sent
 * [com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE] days before the
 * brand's resolution deadline, and fans out one [SendMsrpEnforcementEmailJob] per brand. The job handler does the
 * per-brand payload load, Braze send, and milestone write so this task stays fast regardless of cohort size.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementReminderFirstEligibilityTask @Inject constructor(
    private val brandsFetcher: MsrpEnforcementReminderFirstBrandsFetcher,
    private val jobPublisher: JobPublisher,
) : Task {

    override fun doWork() {
        val jobs = brandsFetcher.loadBrandTokens().map { brandToken ->
            SendMsrpEnforcementEmailJob(brandToken = brandToken, emailType = REMINDER_FIRST)
        }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
