package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandWidgetResponse
import com.faire.shop_integration.faire.BrandWidgetClient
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
internal class GetBrandWidgetAction @Inject constructor(
    private val brandWidgetClient: BrandWidgetClient,
    private val brandLinkScoping: BrandLinkScoping,
) : WebAction {

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/brand-widget")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBrandWidget(): GetBrandWidgetResponse {
        val brandWidgetInfo = brandWidgetClient.getBrandWidgetInfo(brandLinkScoping.faireBrandToken)

        return GetBrandWidgetResponse(
            widgetToken = brandWidgetInfo.brandWidgetToken,
            brandName = brandWidgetInfo.brandName,
            widgetStatus = brandWidgetInfo.widgetStatus,
            brandToken = brandLinkScoping.faireBrandToken.id,
        )
    }
}
