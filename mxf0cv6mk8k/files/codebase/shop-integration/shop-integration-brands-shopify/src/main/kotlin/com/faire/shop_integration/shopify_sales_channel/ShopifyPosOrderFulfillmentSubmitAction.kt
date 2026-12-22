package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PosOrderFulfillmentSyncSubmitRequest
import com.faire.shop_integration.PosOrderFulfillmentSyncSubmitResponse
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderFulfillmentSubmitService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class ShopifyPosOrderFulfillmentSubmitAction @Inject constructor(
    private val submitService: FaireBrandOrderFulfillmentSubmitService,
) : WebAction {

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/orders/{shopifyOrderExternalId}/order-fulfillment/submit")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun handleRequest(
        @PathParam("shopifyOrderExternalId") shopifyOrderExternalId: String,
        @RequestBody request: PosOrderFulfillmentSyncSubmitRequest,
    ): PosOrderFulfillmentSyncSubmitResponse {
        submitService.submitManualFulfillment(shopifyOrderExternalId, request)
        return PosOrderFulfillmentSyncSubmitResponse()
    }
}
