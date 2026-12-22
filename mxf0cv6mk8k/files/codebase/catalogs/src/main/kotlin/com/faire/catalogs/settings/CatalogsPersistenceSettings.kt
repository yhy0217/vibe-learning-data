package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object CatalogsPersistenceSettings : ObjectSettingsCollectionDefinition(ProductArea.CATALOGS_MIGRATION) {
    val CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Enable the product variation map to be updated out of band",
        defaultValue = DurationValue.ofSeconds(1),
        defaultTestValue = DurationValue.zero,
    )
}
