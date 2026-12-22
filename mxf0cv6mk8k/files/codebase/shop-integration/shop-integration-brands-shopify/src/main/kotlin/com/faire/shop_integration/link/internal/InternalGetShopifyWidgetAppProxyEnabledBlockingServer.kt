package com.faire.shop_integration.link.internal

import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.retailers.pos.internal.GetShopifyWidgetAppProxyEnablementInternalRequest
import com.faire.retailers.pos.internal.RetailersPosInternalGetShopifyWidgetAppProxyEnabledInternalBlockingServer
import com.faire.shop_integration.GetShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class InternalGetShopifyWidgetAppProxyEnabledBlockingServer @Inject constructor(
    private val faireDirectShopifyWidgetSettingService: FaireDirectShopifyWidgetSettingService,
) : WebAction, RetailersPosInternalGetShopifyWidgetAppProxyEnabledInternalBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetShopifyWidgetAppProxyEnabledInternal(
        request: GetShopifyWidgetAppProxyEnablementInternalRequest,
    ): GetShopifyWidgetAppProxyEnablementResponse {
        requireNotNull(request.merchantId) { "Merchant ID is required" }
        val configurableWholesaleStorefront = request.configurableWholesaleStorefront == true
        val isEnabled = faireDirectShopifyWidgetSettingService.isAppProxyAvailableByMerchantId(
            merchantId = request.merchantId!!,
            previewBrandToken = request.previewBrandToken,
            configurableWholesaleStorefront = configurableWholesaleStorefront,
        )

        if (configurableWholesaleStorefront) {
            return GetShopifyWidgetAppProxyEnablementResponse(isConfigurableWholesaleStorefrontEnabled = isEnabled)
        }
        return GetShopifyWidgetAppProxyEnablementResponse(isEnabled = isEnabled)
    }
}
