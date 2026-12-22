package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object AdminRestockNotificationSettings : ObjectSettingsCollectionDefinition(ProductArea.UPMARKET_PLUS) {
    val ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Gates API calls as well as event consumption, killing both new incoming requests and existing requests",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-02",
    )
}
