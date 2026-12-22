package com.faire.catalogs.settings

import com.faire.catalogs.settings.RetailerProductRequirementsSettings.REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.settings.configuration.SettingConfigurationModule

internal object RetailerProductRequirementsSettingsModule :
    SettingConfigurationModule(RetailerProductRequirementsSettings) {
    override fun configureValues() {
        setting(REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS) {
            staging { singleValue { setOf() } }
            production { singleValue { setOf() } }
        }
    }
}
