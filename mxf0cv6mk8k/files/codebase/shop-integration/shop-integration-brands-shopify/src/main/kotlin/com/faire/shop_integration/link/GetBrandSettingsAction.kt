package com.faire.shop_integration.link

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.RetailerPosGetBrandSettingsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkSettingsCRUDService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetBrandSettingsAction @Inject constructor(
    private val brandLinkSettingsCRUDService: BrandLinkSettingsCRUDService,
    private val linkScoping: BrandLinkScoping,
) : WebAction {
    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/settings")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getBrandSettings(): RetailerPosGetBrandSettingsResponse {
        return handleRequest()
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/settings")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandSettingsForShopifySalesChannel(): RetailerPosGetBrandSettingsResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(): RetailerPosGetBrandSettingsResponse {
        return RetailerPosGetBrandSettingsResponse(
            brandLinkSettingsCRUDService.getBrandSettings(
                brandLinkId = linkScoping.brandLinkId,
            ),
        )
    }
}
