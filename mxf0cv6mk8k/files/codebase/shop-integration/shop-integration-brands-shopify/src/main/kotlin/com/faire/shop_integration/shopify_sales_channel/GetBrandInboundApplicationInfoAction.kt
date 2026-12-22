package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandInboundApplicationInfoResponse
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

/**
 * Returns the inbound application info for the merchant's brand
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetBrandInboundApplicationInfoAction @Inject constructor(
    private val shopifySalesChannelService: ShopifySalesChannelService,
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/brand-inbound-application-info")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Unauthenticated
    fun getBrandInboundApplicationInfo(): GetBrandInboundApplicationInfoResponse {
        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()
        return handleRequest(shopifyStoreId)
    }

    @VisibleForTesting
    fun handleRequest(shopifyStoreId: ShopifyStoreId): GetBrandInboundApplicationInfoResponse {
        val brandInboundApplicationInfo = shopifySalesChannelService.getBrandInboundApplicationInfo(shopifyStoreId)
        return GetBrandInboundApplicationInfoResponse(shopifyBrandInboundApplicationInfo = brandInboundApplicationInfo)
    }
}
