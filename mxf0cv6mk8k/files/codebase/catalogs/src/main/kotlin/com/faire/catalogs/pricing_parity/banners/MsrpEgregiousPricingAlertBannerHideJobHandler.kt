package com.faire.catalogs.pricing_parity.banners
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerHideJob
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerHideJobHandler @Inject constructor(
    private val egregiousPricingAlertBannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
) : JobHandler<MsrpEgregiousPricingAlertBannerHideJob> {
    override fun handle(job: MsrpEgregiousPricingAlertBannerHideJob): JobRun {
        for (brandToken in job.brandTokens) {
            egregiousPricingAlertBannerEventPublisher.maybePublishHideIfNoActiveEgregiousAlert(brandToken)
        }
        return JobRun.done()
    }
}
