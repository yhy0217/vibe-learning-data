package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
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

internal data class ShopifyPullAllSellingPlanGroupsJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPullAllSellingPlanGroupsJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ShopifyPullAllSellingPlanGroupsJob>(useReplica = true) {
    override fun handleInTokenScope(job: ShopifyPullAllSellingPlanGroupsJob): JobRun {
        if (!productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(posLinkScoping.posLinkId)) {
            return JobRun.skip("Shopify selling plan sync is disabled")
        }
        jobPublisher.publish(ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkScoping.posLinkToken))
        jobPublisher.publish(ShopifyPullExistingSellingPlanGroupsJob(posLinkToken = posLinkScoping.posLinkToken))
        return JobRun.done()
    }
}
