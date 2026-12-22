package com.faire.layout

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object GridComponentSetting : ObjectSettingsCollectionDefinition(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE) {
    val ENABLE_NEW_GRID_COMPONENTS_260723:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When on, retailer web and iOS render the SDUI GridComponent with the Community grid " +
                "layout instead of the legacy grid layout. The backend does not read this flag; it only " +
                "exposes it to clients. Delete once fully rolled out.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-10-23",
            exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_ANDROID, RETAILER_IOS),
        )

    val ENABLE_TILE_GRID_COMPONENT_260821:
        FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
            identifierType = RetailerTokenInSession,
            docs = "When on, migrated grid recommenders render the dedicated tile grid SDUI component instead of " +
                "the generic GridComponent. Scoped to the retailer Android app while the other clients catch up; " +
                "every other surface keeps the existing rendering path. Delete once fully rolled out.",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-11-21",
            exposeToPages = exposeToPages(PUBLIC, RETAILER_ANDROID),
        )
}
