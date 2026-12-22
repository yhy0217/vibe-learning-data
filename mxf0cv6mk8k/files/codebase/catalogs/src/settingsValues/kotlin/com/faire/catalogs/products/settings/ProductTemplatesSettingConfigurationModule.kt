package com.faire.catalogs.products.settings

import com.faire.catalogs.products.settings.ProductTemplatesSetting.ENABLE_PRODUCT_TEMPLATES_260914
import com.faire.settings.configuration.SettingConfigurationModule

internal object ProductTemplatesSettingConfigurationModule : SettingConfigurationModule(ProductTemplatesSetting) {
    override fun configureValues() {
        setting(ENABLE_PRODUCT_TEMPLATES_260914) {
            staging { singleValue { false } }
            production { singleValue { false } }
        }
    }
}
