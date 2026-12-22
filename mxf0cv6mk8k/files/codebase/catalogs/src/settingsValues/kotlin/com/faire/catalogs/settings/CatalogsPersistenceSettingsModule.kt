package com.faire.catalogs.settings

import com.faire.catalogs.settings.CatalogsPersistenceSettings.CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object CatalogsPersistenceSettingsModule : SettingConfigurationModule(CatalogsPersistenceSettings) {
    override fun configureValues() {
        setting(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW) {
            productionAndStaging { singleValue { DurationValue.ofMillis(300) } }
        }
    }
}
