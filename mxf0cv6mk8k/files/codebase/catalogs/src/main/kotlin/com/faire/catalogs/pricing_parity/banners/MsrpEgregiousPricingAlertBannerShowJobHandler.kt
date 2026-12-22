package com.faire.catalogs.pricing_parity.banners
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerShowJob
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerShowJobHandler @Inject constructor(
    private val egregiousPricingAlertBannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
) : JobHandler<MsrpEgregiousPricingAlertBannerShowJob> {
    override fun handle(job: MsrpEgregiousPricingAlertBannerShowJob): JobRun {
        for (brandToken in job.brandTokens) {
            egregiousPricingAlertBannerEventPublisher.maybePublishShow(brandToken)
        }
        return JobRun.done()
    }
}
