package com.faire.settings

import com.faire.settings.configuration.SettingConfigurationModule

internal object RetailerRecommenderSettingConfigurationModule : SettingConfigurationModule(RetailerRecommenderSetting) {
    override fun configureValues() {
        setting(RetailerRecommenderSetting.BACKEND_LAYOUT_TIMEOUT_TIME_MS_221129) {
            staging { singleValue { 5000L } }
            production { singleValue { 5000L } }
        }
    }
}
