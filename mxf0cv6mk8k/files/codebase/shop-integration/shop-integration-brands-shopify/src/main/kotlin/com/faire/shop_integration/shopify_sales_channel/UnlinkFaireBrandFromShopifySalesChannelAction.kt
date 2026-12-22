package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.UnlinkFaireBrandFromShopifySalesChannelResponse
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkFaireBrandFromShopifySalesChannelAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
) : WebAction {
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/unlink")
    @Suppress("EndpointBodyShouldExtendMessage")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun unlink(): UnlinkFaireBrandFromShopifySalesChannelResponse {
        brandLinkManager.unlinkFromShopifySalesChannel()

        return UnlinkFaireBrandFromShopifySalesChannelResponse()
    }
}
