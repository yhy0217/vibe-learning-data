package com.faire.product

import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.settings.configuration.SettingConfigurationModule

internal object BackendProductLocalizationSettingsConfigurationModule :
    SettingConfigurationModule(BackendProductLocalizationSettings) {
    override fun configureValues() {
        setting(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724) {
            staging { singleValue { true } }
            production { singleValue { false } }
        }
    }
}
