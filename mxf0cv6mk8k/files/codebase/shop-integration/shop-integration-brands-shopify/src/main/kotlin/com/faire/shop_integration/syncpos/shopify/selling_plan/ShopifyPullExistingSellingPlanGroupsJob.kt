package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ShopifyPullExistingSellingPlanGroupsJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val lastFetchedExistingGroupCursor: ExternalSellingPlanGroupId? = null,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPullExistingSellingPlanGroupsJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val jobLocker: JobLocker,
    private val jobPublisher: JobPublisher,
    private val pagedPullService: ShopifySellingPlanGroupPagedPullService,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ShopifyPullExistingSellingPlanGroupsJob>(useReplica = true) {
    override fun handleInTokenScope(job: ShopifyPullExistingSellingPlanGroupsJob): JobRun {
        if (!productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(posLinkScoping.posLinkId)) {
            return JobRun.skip("Shopify selling plan sync is disabled")
        }

        return jobLocker.getLockAndDoWork(
            lockName = ShopifySellingPlanGroupPullPageLock.existingGroupsLockName(posLinkScoping.posLinkToken),
            handleNotAcquired = { reason -> JobRun.retry(reason) },
        ) {
            val nextPage = pagedPullService.publishPullsForNextExistingGroupsPage(
                posLinkToken = job.posLinkToken,
                lastFetchedExistingGroupCursor = job.lastFetchedExistingGroupCursor,
            )
            if (nextPage != null) {
                jobPublisher.publish(
                    job = job.copy(lastFetchedExistingGroupCursor = ExternalSellingPlanGroupId(nextPage.nextCursor)),
                    delay = nextPage.nextPullDelay,
                )
            }
            JobRun.done()
        }
    }
}
