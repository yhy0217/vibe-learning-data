package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.DismissShopifyBannerRequest
import com.faire.shop_integration.DismissShopifyBannerResponse
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class DismissShopifySalesChannelBannerAction @Inject constructor(
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
) : WebAction {
    @Post("$API_BRAND_PATH/dismiss-shopify-banner")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun dismissBannerBrandPortal(
        @RequestBody request: DismissShopifyBannerRequest,
    ): DismissShopifyBannerResponse {
        return handleRequest(request)
    }

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/dismiss-shopify-banner")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun dismissBannerSalesChannel(
        @RequestBody request: DismissShopifyBannerRequest,
    ): DismissShopifyBannerResponse {
        return handleRequest(request)
    }

    @VisibleForTesting
    internal fun handleRequest(request: DismissShopifyBannerRequest): DismissShopifyBannerResponse {
        val dismissedAt = request.dismissedAt
            ?: throw BadRequestException("The request must contain a dismissedAt timestamp")
        val bannerType = request.bannerType
            ?: throw BadRequestException("The request must contain a bannerType")

        shopifySalesChannelBannerService.dismissBanner(
            dismissedAt = dismissedAt,
            bannerType = bannerType,
        )

        return DismissShopifyBannerResponse()
    }
}
