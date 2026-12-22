package com.faire.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object RetailerRecommenderSetting : ObjectSettingsCollectionDefinition(ProductArea.LOGGED_IN_HOMEPAGE) {
    val BACKEND_LAYOUT_TIMEOUT_TIME_MS_221129: ConfigurationSetting<Long, Unit>
        by configuration(
            identifierType = NoIdentifier,
            docs = "Timeout limit for backend layout to go time out to prevent the upstream logic and API to go timeout",
            defaultValue = 5000L,
        )
}
