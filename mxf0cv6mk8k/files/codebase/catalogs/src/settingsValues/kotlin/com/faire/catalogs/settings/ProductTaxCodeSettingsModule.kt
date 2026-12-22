package com.faire.catalogs.settings

import com.faire.catalogs.settings.ProductTaxCodeSettings.AMTCC_TOKENS_PER_JOB
import com.faire.settings.configuration.SettingConfigurationModule

internal object ProductTaxCodeSettingsModule : SettingConfigurationModule(ProductTaxCodeSettings) {
    override fun configureValues() {
        setting(AMTCC_TOKENS_PER_JOB) {
            staging { singleValue { 10_000 } }
            production { singleValue { 10_000 } }
        }
    }
}
