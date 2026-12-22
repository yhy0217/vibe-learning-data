package com.faire.product

import com.faire.product.BackendProductsPersistenceSettings.MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object BackendProductsPersistenceSettingsModule :
    SettingConfigurationModule(BackendProductsPersistenceSettings) {
    override fun configureValues() {
        setting(MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW) {
            productionAndStaging { singleValue { DurationValue.ofMillis(300) } }
        }
    }
}
