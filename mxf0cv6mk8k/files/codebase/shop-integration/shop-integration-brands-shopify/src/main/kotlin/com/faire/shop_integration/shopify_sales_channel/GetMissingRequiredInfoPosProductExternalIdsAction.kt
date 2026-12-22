package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetMissingRequiredInfoPosProductExternalIdsResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.link.brand.BrandPosProductService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetMissingRequiredInfoPosProductExternalIdsAction @Inject constructor(
    private val brandPosProductService: BrandPosProductService,
) : WebAction {
    @Get("$API_BRAND_PATH/products-missing-required-info")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getProducts(): GetMissingRequiredInfoPosProductExternalIdsResponse {
        return handleRequest(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL)
    }

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/products-missing-required-info")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getProductsSalesChannel(): GetMissingRequiredInfoPosProductExternalIdsResponse {
        return handleRequest(ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL)
    }

    @VisibleForTesting
    internal fun handleRequest(
        bannerType: ShopifySalesChannelBannerType,
    ): GetMissingRequiredInfoPosProductExternalIdsResponse {
        return GetMissingRequiredInfoPosProductExternalIdsResponse(
            posProductExternalIds = brandPosProductService.getProductsMissingRequiredInfoByBannerType(bannerType),
        )
    }
}
