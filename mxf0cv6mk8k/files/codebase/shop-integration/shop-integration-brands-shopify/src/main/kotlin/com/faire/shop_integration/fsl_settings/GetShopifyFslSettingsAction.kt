package com.faire.shop_integration.fsl_settings

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.MultiServiceSettingRegistry
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient
import com.faire.shop_integration.GetShopifyFslSettingsResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifyFslSettingsAction @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val multiServiceSettingRegistry: MultiServiceSettingRegistry,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/fsl-settings")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getFslSettings(): GetShopifyFslSettingsResponse {
        val brandToken = brandLinkScoping.faireBrandToken

        val settingsMap = multiServiceSettingRegistry.getBrandSettingsValuesToSerialize(
            brandToken,
            SerializeToClient.SHOPIFY_SALES_CHANNEL,
        )

        return GetShopifyFslSettingsResponse(
            settings = settingsMap.mapValues { (_, value) -> value.toString() },
        )
    }
}
