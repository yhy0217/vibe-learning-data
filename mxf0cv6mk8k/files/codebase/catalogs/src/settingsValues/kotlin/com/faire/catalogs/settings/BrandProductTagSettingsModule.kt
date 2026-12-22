package com.faire.catalogs.settings

import com.faire.catalogs.settings.BrandProductTagSettings.MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT
import com.faire.settings.configuration.SettingConfigurationModule

internal object BrandProductTagSettingsModule : SettingConfigurationModule(BrandProductTagSettings) {
    override fun configureValues() {
        setting(MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT) {
            productionAndStaging { singleValue { 250 } }
        }
    }
}
