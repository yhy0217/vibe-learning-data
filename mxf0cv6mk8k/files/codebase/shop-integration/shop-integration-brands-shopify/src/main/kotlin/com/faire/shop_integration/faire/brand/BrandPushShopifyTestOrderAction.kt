package com.faire.shop_integration.faire.brand

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.PushShopifyTestOrderResponse
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class BrandPushShopifyTestOrderAction @Inject constructor(
    private val shopifyTestOrderService: ShopifyTestOrderService,
) : WebAction {

    @Post("$API_BRAND_PATH/push-shopify-test-order")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun sendShopifyTestOrder(): PushShopifyTestOrderResponse {
        return handleRequest()
    }

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/push-shopify-test-order")
    @Suppress("EndpointBodyShouldExtendMessage")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun sendShopifyTestOrderSalesChannel(): PushShopifyTestOrderResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(): PushShopifyTestOrderResponse {
        return shopifyTestOrderService.pushTestOrder()
    }
}
