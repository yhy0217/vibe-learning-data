package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.conflict
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.shop_integration.GoLiveWholesaleStorefrontResponse
import com.faire.shop_integration.faire.BrandWidgetClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingService
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GoLiveWholesaleStorefrontAction @Inject constructor(
    private val brandWidgetClient: BrandWidgetClient,
    private val faireDirectShopifyWidgetSettingService: FaireDirectShopifyWidgetSettingService,
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) : WebAction {

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/wholesale-storefront/go-live")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun goLive(): GoLiveWholesaleStorefrontResponse {
        val brandToken = brandLinkScoping.faireBrandToken
        val markedResponse = brandWidgetClient.setBrandWidgetAddedToSite(
            brandToken = brandToken,
            targetWidgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
            source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
            defaultCopyLocaleKey = shopLocaleKey(),
        )
        if (markedResponse.widgetStatus != ConfigurableWidgetStatus.ADDED_TO_SITE) {
            throw conflict("Brand has no configurable widget to go live with", entityToken = brandToken)
        }
        faireDirectShopifyWidgetSettingService.enableConfigurableWholesaleStorefront(brandToken)

        return GoLiveWholesaleStorefrontResponse(
            isConfigurableWholesaleStorefrontEnabled = true,
            widgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
        )
    }

    private fun shopLocaleKey(): LocaleKey? = transactor.callReplicaReadOnly { session ->
        PosLinkQueries.findByToken(session, brandLinkScoping.posLinkToken).shopLocale
    }?.let(LocaleKey::parseOrNull)
}
