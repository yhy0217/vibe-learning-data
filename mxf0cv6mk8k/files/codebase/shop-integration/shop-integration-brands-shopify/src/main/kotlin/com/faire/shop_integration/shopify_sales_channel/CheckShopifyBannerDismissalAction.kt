package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.CheckShopifyBannerDismissalResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class CheckShopifyBannerDismissalAction @Inject constructor(
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/check-shopify-banner-dismissal")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun checkBannerDismissal(
        @QueryParam("banner_type") bannerType: ShopifySalesChannelBannerType?,
    ): CheckShopifyBannerDismissalResponse {
        return handleRequest(bannerType)
    }

    @VisibleForTesting
    internal fun handleRequest(bannerType: ShopifySalesChannelBannerType?): CheckShopifyBannerDismissalResponse {
        val validatedBannerType = bannerType
            ?: throw BadRequestException("Missing or invalid banner_type query parameter")

        val isDismissed = shopifySalesChannelBannerService.checkBannerDismissed(
            bannerType = validatedBannerType,
        )

        return CheckShopifyBannerDismissalResponse(isDismissed = isDismissed)
    }
}
