package com.faire.misk.web

import com.faire.misk.web.MiskWebExceptionSettings.ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103
import com.faire.settings.configuration.SettingConfigurationModule

internal object MiskWebExceptionSettingsConfigurationModule :
    SettingConfigurationModule(MiskWebExceptionSettings) {
    override fun configureValues() {
        setting(ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
