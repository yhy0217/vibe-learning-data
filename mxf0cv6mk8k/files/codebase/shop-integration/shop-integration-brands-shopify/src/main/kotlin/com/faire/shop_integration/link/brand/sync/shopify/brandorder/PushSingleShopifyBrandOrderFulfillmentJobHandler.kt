package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Automatically pushes Faire shipments as Shopify fulfillments to Shopify for
 * a single brand order, if order sync is enabled and it is in the appropriate state
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class PushSingleShopifyBrandOrderFulfillmentJobHandler @Inject internal constructor(
    private val shopifyFulfillmentPushService: ShopifyFulfillmentPushService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, PushSingleShopifyBrandOrderFulfillmentJob>() {
    override fun handleInTokenScope(job: PushSingleShopifyBrandOrderFulfillmentJob): JobRun {
        val fulfillmentPushResult = shopifyFulfillmentPushService.pushFulfillments(
            listOf(job.matchId),
        ).single()
        return when (fulfillmentPushResult) {
            is FulfillmentPushResult.Error -> JobRun.abort(fulfillmentPushResult.message)
            is FulfillmentPushResult.Skip -> JobRun.skip(fulfillmentPushResult.message)
            is FulfillmentPushResult.Success -> JobRun.done()
        }
    }
}
