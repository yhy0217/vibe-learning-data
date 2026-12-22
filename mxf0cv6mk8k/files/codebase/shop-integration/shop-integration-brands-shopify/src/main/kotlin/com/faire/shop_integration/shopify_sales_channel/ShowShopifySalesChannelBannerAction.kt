package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.ShowShopifySalesChannelBannerRequest
import com.faire.shop_integration.ShowShopifySalesChannelBannerResponse
import com.faire.shop_integration.web.NonMutatingForShopifyImpersonation
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShowShopifySalesChannelBannerAction @Inject constructor(
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$API_BRAND_PATH/show-banner")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun showBanner(
        @RequestBody request: ShowShopifySalesChannelBannerRequest,
    ): ShowShopifySalesChannelBannerResponse {
        return handleRequest(request)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Post("$SHOPIFY_SALES_CHANNEL_PATH/show-banner")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @NonMutatingForShopifyImpersonation
    @LogRequest
    fun showBannerForShopifySalesChannel(
        @RequestBody request: ShowShopifySalesChannelBannerRequest,
    ): ShowShopifySalesChannelBannerResponse {
        return handleRequest(request)
    }

    internal fun handleRequest(request: ShowShopifySalesChannelBannerRequest): ShowShopifySalesChannelBannerResponse {
        val bannerType = requireRequestNotNull(request.bannerType) {
            "The request must contain a banner type"
        }
        return ShowShopifySalesChannelBannerResponse(
            showBanner = shopifySalesChannelBannerService.shouldShowBanner(bannerType),
        )
    }
}
