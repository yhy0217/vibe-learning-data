package com.faire.catalogs.settings

import com.faire.catalogs.settings.CatalogsBulkEditorSetting.ENABLE_BULK_EDITOR_UPDATE_WITH_FILTER_260618
import com.faire.settings.configuration.SettingConfigurationModule

internal object CatalogsBulkEditorSettingConfigurationModule : SettingConfigurationModule(CatalogsBulkEditorSetting) {
    override fun configureValues() {
        setting(ENABLE_BULK_EDITOR_UPDATE_WITH_FILTER_260618) {
            staging {
                singleValue { true }
            }
            production {
                singleValue { false }
            }
        }
    }
}
