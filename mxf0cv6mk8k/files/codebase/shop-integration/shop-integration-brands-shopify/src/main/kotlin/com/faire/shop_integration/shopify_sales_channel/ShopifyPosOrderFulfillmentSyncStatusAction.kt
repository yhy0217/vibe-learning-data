package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetPosOrderFulfillmentSyncStatusResponse
import com.faire.shop_integration.faire.brand.sync.brandorder.BrandOrderFulfillmentSyncStatusService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class ShopifyPosOrderFulfillmentSyncStatusAction @Inject constructor(
    private val syncStatusService: BrandOrderFulfillmentSyncStatusService,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/orders/{shopifyOrderExternalId}/order-fulfillment-sync-status")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getOrderFulfillmentSyncStatus(
        @PathParam("shopifyOrderExternalId") shopifyOrderExternalId: String,
    ): GetPosOrderFulfillmentSyncStatusResponse {
        return syncStatusService.getStatus(shopifyOrderExternalId)
    }
}
