package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ShopifyBrandSellingPlanRefetchJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@OperationalDoc(
    purpose = "Refetches the Shopify selling plans of product options whose fetch failed during the product pull.",
    failureImpact = "Affected options keep stale or missing selling plan data until the next sweep retries them or a " +
        "group webhook updates them. No Faire product fields are changed.",
)
internal class ShopifyBrandSellingPlanRefetchJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val jobLocker: JobLocker,
    private val jobPublisher: JobPublisher,
    private val refetchService: ShopifySellingPlanRefetchService,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ShopifyBrandSellingPlanRefetchJob>(useReplica = true) {
    override fun handleInTokenScope(job: ShopifyBrandSellingPlanRefetchJob): JobRun {
        val posLinkId = posLinkScoping.posLinkId
        val shouldUseSellingPlansToDetectPreorderProducts =
            productPullConfigurationProvider.isLinkingWithSellingPlanSyncEnabled(posLinkId) ||
                productPullConfigurationProvider.isPreorderSyncWithSellingPlansSelected(posLinkId)
        if (!shouldUseSellingPlansToDetectPreorderProducts) {
            return JobRun.skip("Shopify selling plan sync is disabled")
        }

        return jobLocker.getLockAndDoWork(
            lockName = ShopifySellingPlanRefetchLock.lockName(posLinkScoping.posLinkToken),
            handleNotAcquired = { reason -> JobRun.retry(reason) },
        ) {
            val hasMoreDueRequests = refetchService.refetchSellingPlansForDueRequests()
            if (hasMoreDueRequests) {
                jobPublisher.publish(ShopifyBrandSellingPlanRefetchJob(posLinkToken = posLinkScoping.posLinkToken))
            }
            JobRun.done()
        }
    }
}
