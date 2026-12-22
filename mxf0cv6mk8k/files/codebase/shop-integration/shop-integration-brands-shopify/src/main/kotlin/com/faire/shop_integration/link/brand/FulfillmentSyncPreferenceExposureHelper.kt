package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class FulfillmentSyncPreferenceExposureHelper @Inject internal constructor(
    private val settings: Settings,
) {
    fun maskWhenDisabled(
        brandToken: Token<BRAND>,
        brandSettings: RetailerPosBrandLinkSettings,
    ): RetailerPosBrandLinkSettings {
        val shouldHide = !settings.get(brandToken, ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106)
        return if (shouldHide) brandSettings.copy(fulfillmentSyncPreference = null) else brandSettings
    }
}
