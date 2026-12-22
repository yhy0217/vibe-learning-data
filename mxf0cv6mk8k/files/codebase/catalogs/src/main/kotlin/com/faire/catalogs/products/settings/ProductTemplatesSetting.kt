package com.faire.catalogs.products.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.PRODUCT_LISTING_QUALITY
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ProductTemplatesSetting : ObjectSettingsCollectionDefinition(PRODUCT_LISTING_QUALITY) {
    val ENABLE_PRODUCT_TEMPLATES_260914: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Enables Product Templates (create/update/delete/list and apply) for a brand.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-14",
    )
}
