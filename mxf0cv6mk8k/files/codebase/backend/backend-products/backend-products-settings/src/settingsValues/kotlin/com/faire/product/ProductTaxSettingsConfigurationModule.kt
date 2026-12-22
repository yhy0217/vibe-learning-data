package com.faire.product

import com.faire.product.ProductTaxSettings.RECALCULATE_TAX_ON_BRAND_ORDERS_THROTTLE_WINDOW
import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object ProductTaxSettingsConfigurationModule : SettingConfigurationModule(ProductTaxSettings) {
    override fun configureValues() {
        setting(RECALCULATE_TAX_ON_BRAND_ORDERS_THROTTLE_WINDOW) {
            productionAndStaging { singleValue { DurationValue.ofSeconds(2) } }
        }
    }
}
