package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderCancelService.CancelOrderResult
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Automatically cancels a single brand order on Shopify, if order sync is enabled and it is in the appropriate state
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class CancelSingleBrandOrderOnShopifyJobHandler @Inject internal constructor(
    private val shopifyBrandOrderCancelService: ShopifyBrandOrderCancelService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, CancelSingleBrandOrderOnShopifyJob>() {
    override fun handleInTokenScope(job: CancelSingleBrandOrderOnShopifyJob): JobRun {
        return when (val cancelOrderResult = shopifyBrandOrderCancelService.cancelOrders(listOf(job.matchId)).single()) {
            is CancelOrderResult.Error -> JobRun.abort(cancelOrderResult.message)
            is CancelOrderResult.Skip -> JobRun.skip(cancelOrderResult.message)
            is CancelOrderResult.Success -> JobRun.done()
        }
    }
}
