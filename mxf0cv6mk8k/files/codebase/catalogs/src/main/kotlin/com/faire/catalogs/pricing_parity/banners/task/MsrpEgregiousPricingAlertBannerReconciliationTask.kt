package com.faire.catalogs.pricing_parity.banners.task
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerHideJob
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerShowJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RECONCILIATION_JOB_BRAND_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerReconciliationTask @Inject constructor(
    private val clock: Clock,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val transactor: Transactor,
) : Task {
    override fun doWork() {
        val brandSets = transactor.callPrimaryReadOnly { session ->
            MsrpEnforcementEligibilityResolver.globalAlertEnabledBrandsForEgregiousBannerReconciliation(
                session = session,
                settings = settings,
                clock = clock,
                deadlineResolver = deadlineResolver,
            )
        }

        publishInChunks(brandSets.showBrands, ::MsrpEgregiousPricingAlertBannerShowJob)
        publishInChunks(brandSets.hideBrands, ::MsrpEgregiousPricingAlertBannerHideJob)
    }

    private fun publishInChunks(
        brandTokens: Set<Token<BRAND>>,
        createJob: (List<Token<BRAND>>) -> MqJob,
    ) {
        if (brandTokens.isEmpty()) return
        jobPublisher.publishInBatch(
            brandTokens.chunked(RECONCILIATION_JOB_BRAND_CHUNK_SIZE).map(createJob),
        )
    }
}
