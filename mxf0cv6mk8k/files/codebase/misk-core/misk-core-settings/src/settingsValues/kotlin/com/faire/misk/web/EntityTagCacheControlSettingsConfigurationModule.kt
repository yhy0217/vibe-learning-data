package com.faire.misk.web

import com.faire.settings.configuration.SettingConfigurationModule

internal object EntityTagCacheControlSettingsConfigurationModule :
    SettingConfigurationModule(EntityTagCacheControlSettings) {
    override fun configureValues() {
        setting(EntityTagCacheControlSettings.DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR) {
            // Kill switch off in both environments (interceptor enabled).
            staging { singleValue { false } }
            production { singleValue { false } }
        }
        setting(EntityTagCacheControlSettings.ENTITY_TAG_CACHE_CONTROL_MAX_AGE_SECONDS) {
            // Shorter in staging so we don't wait out a 5-minute TTL every time we test this.
            staging { singleValue { 60 } }
            production { singleValue { 300 } }
        }
    }
}
