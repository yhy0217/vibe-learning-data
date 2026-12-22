package com.faire.catalogs.client

import com.faire.catalogs.client.BackendProductsCacheSettings.BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object BackendProductsCacheSettingsConfigurationModule :
    SettingConfigurationModule(BackendProductsCacheSettings) {
    override fun configureValues() {
        setting(BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT) {
            staging { singleValue { DurationValue.ofMillis(100) } }
            production { singleValue { DurationValue.ofMillis(100) } }
        }
    }
}
