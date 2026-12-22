package com.faire.product

import com.faire.product.ProductSettings.BULK_UPDATE_PRODUCT_LIFECYCLE_STATE_EXECUTOR_THREAD_POOL_SIZE
import com.faire.settings.configuration.SettingConfigurationModule

internal object ProductSettingsConfigurationModule : SettingConfigurationModule(ProductSettings) {
    override fun configureValues() {
        // Restarting the `backend-web` pods is required for this setting to take effect if the setting value is changed.
        setting(BULK_UPDATE_PRODUCT_LIFECYCLE_STATE_EXECUTOR_THREAD_POOL_SIZE) {
            staging { singleValue { 4 } }
            production { singleValue { 16 } }
        }
    }
}
