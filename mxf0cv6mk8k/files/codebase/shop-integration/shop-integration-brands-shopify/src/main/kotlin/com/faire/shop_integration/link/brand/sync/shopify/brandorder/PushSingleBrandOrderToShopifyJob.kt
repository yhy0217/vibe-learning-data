package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publish this job when a specific order must be synchronized to Shopify. This generally should be published when we
 * receive an event that the order has changed.
 *
 * This job is published by an event triggered by the PullSingleFaireBrandOrderJob, which is triggered on POS order
 * events. In tandem, these two jobs should ensure order updates are immediately propagated from Faire to Shopify
 */
internal data class PushSingleShopifyBrandOrderJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val match: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class PushSingleShopifyBrandOrderJobHandler @Inject internal constructor(
    private val pushService: ShopifyBrandOrderPushService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushSingleShopifyBrandOrderJob>() {

    override fun handleInTokenScope(job: PushSingleShopifyBrandOrderJob): JobRun {
        pushService.pushSpecificOrder(job.match)
        return JobRun.done()
    }
}
