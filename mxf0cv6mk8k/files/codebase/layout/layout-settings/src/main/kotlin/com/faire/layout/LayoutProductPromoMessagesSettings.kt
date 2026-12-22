package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenOrLoggedOutSessionToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object LayoutProductPromoMessagesSettings : ObjectSettingsCollectionDefinition(ProductArea.BRAND_PROMOS) {
    val ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = RetailerTokenOrLoggedOutSessionToken,
        docs = "Enable switch for the /product-promo-messages read endpoint served by the Layout " +
            "Service. Defaults to false so the extracted endpoint returns an empty response and " +
            "routes nothing live until the PDP extraction is ready to take traffic.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-05",
        productArea = ProductArea.BRAND_PROMOS,
        recordAccessInActionMetadata = true,
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )
}
