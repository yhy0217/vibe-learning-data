package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object BrandProductTagSettings : ObjectSettingsCollectionDefinition(ProductArea.BRAND_PRODUCT_TAGS) {
    val MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Maximum number of custom product tags that can be assigned to a single product.",
        defaultValue = 250,
        defaultTestValue = 250,
    )
}
