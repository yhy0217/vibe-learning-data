package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpAppealDecisionEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailSender
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpAppealDecisionEmailJobHandler @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
    private val emailSender: MsrpAppealDecisionEmailSender,
) : JobHandler<SendMsrpAppealDecisionEmailJob> {

    override fun handle(job: SendMsrpAppealDecisionEmailJob): JobRun {
        val decidedAfter = clock.currentDateTime()
            .minusDays(settings.get(MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS).toInt())
        val failure = emailSender.sendForBrand(job.brandToken, decidedAfter)
            ?: return JobRun.done()
        return JobRun.retry(
            "MSRP appeal decision email for brand ${job.brandToken} was not enqueued ($failure); " +
                "leaving the decided appeals unstamped",
        )
    }
}
