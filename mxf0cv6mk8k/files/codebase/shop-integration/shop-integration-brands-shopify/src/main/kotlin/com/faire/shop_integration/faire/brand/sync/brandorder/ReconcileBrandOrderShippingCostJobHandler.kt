package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@OperationalDoc(
    purpose = "Clears shipping-cost holds after local Faire order changes, then refreshes the Shopify fulfillment tags.",
    failureImpact = """
        The queue retries failures. Until reconciliation succeeds, brands can see an outdated shipping-cost hold
        and Shopify tags; Shopify order pushes proceed independently.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class ReconcileBrandOrderShippingCostJobHandler @Inject internal constructor(
    private val shippingCostLifecycleService: BrandOrderShippingCostLifecycleService,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, ReconcileBrandOrderShippingCostJob>() {
    override fun handleInTokenScope(job: ReconcileBrandOrderShippingCostJob): JobRun {
        shippingCostLifecycleService.reconcile(job.brandOrderMatchId)
        jobPublisher.publish(RecalculateBrandFulfillmentSyncTagJob(job.identifierToken, job.brandOrderMatchId))
        return JobRun.done()
    }
}
