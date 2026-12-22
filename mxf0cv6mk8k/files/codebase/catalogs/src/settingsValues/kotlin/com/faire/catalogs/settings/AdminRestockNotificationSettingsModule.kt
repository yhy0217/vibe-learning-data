package com.faire.catalogs.settings

import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.settings.configuration.SettingConfigurationModule

internal object AdminRestockNotificationSettingsModule : SettingConfigurationModule(AdminRestockNotificationSettings) {
    override fun configureValues() {
        setting(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
