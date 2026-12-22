package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.shop_integration.RevertGoLiveWholesaleStorefrontResponse
import com.faire.shop_integration.faire.BrandWidgetClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@OperationalDoc(
    purpose = """
        Undoes going live from the Shopify Sales Channel app: hides the wholesale storefront app proxy page on the
        brand's Shopify site, then asks crm to move the configurable widget to SHOPIFY_INSTALL_PENDING. The brand
        stays able to edit the storefront in the configurator.
    """,
    failureImpact = """
        The brand sees an error in the Shopify app and the storefront may stay live, or be hidden while crm still
        reports the widget as added to site. Safe to retry: both steps are idempotent.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class RevertGoLiveWholesaleStorefrontAction @Inject constructor(
    private val brandWidgetClient: BrandWidgetClient,
    private val faireDirectShopifyWidgetSettingService: FaireDirectShopifyWidgetSettingService,
    private val brandLinkScoping: BrandLinkScoping,
) : WebAction {

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/wholesale-storefront/revert-go-live")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun revertGoLive(): RevertGoLiveWholesaleStorefrontResponse {
        val brandToken = brandLinkScoping.faireBrandToken
        faireDirectShopifyWidgetSettingService.hideWholesaleStorefrontProxyPage(brandToken)

        val widgetStatus = brandWidgetClient.setBrandWidgetAddedToSite(
            brandToken = brandToken,
            targetWidgetStatus = ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING,
            source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
        ).widgetStatus

        return RevertGoLiveWholesaleStorefrontResponse(
            isConfigurableWholesaleStorefrontEnabled = false,
            widgetStatus = widgetStatus,
        )
    }
}
