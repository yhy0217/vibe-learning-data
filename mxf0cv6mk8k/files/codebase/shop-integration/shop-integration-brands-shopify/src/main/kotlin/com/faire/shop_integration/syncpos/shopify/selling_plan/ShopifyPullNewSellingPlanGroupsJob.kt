package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyMissingAccessScopeResolver
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ShopifyPullNewSellingPlanGroupsJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val lastFetchedShopifyGroupCursor: String? = null,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPullNewSellingPlanGroupsJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val jobLocker: JobLocker,
    private val jobPublisher: JobPublisher,
    private val pagedPullService: ShopifySellingPlanGroupPagedPullService,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ShopifyPullNewSellingPlanGroupsJob>(useReplica = true) {
    override fun handleInTokenScope(job: ShopifyPullNewSellingPlanGroupsJob): JobRun {
        if (!productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(posLinkScoping.posLinkId)) {
            return JobRun.skip("Shopify selling plan sync is disabled")
        }

        return jobLocker.getLockAndDoWork(
            lockName = ShopifySellingPlanGroupPullPageLock.newGroupsLockName(posLinkScoping.posLinkToken),
            handleNotAcquired = { reason -> JobRun.retry(reason) },
        ) {
            val nextPage = try {
                pagedPullService.publishPullsForNextNewGroupsPage(
                    posLinkToken = job.posLinkToken,
                    lastFetchedShopifyGroupCursor = job.lastFetchedShopifyGroupCursor,
                )
            } catch (e: GraphQLError) {
                if (!ShopifyMissingAccessScopeResolver.isAccessDenied(e)) throw e
                return@getLockAndDoWork JobRun.skip("Shopify access token is missing scopes required to read selling plans")
            }
            if (nextPage != null) {
                jobPublisher.publish(
                    job = job.copy(lastFetchedShopifyGroupCursor = nextPage.nextCursor),
                    delay = nextPage.nextPullDelay,
                )
            }
            JobRun.done()
        }
    }
}
