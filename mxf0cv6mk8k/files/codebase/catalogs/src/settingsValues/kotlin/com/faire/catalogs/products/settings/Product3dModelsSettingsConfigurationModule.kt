package com.faire.catalogs.products.settings

import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.catalogs.products.settings.Product3dModelsSettings.MAX_PRODUCT_3D_MODEL_GLB_BYTES
import com.faire.catalogs.products.settings.Product3dModelsSettings.PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS
import com.faire.settings.configuration.SettingConfigurationModule

internal object Product3dModelsSettingsConfigurationModule : SettingConfigurationModule(Product3dModelsSettings) {
    override fun configureValues() {
        setting(ENABLE_PRODUCT_3D_MODELS_260914) {
            staging { singleValue { true } }
            prerelease { singleValue { true } }
            production { singleValue { false } }
        }

        setting(PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS) {
            staging { singleValue { 300_000L } }
            prerelease { singleValue { 300_000L } }
            production { singleValue { 180_000L } }
        }

        setting(MAX_PRODUCT_3D_MODEL_GLB_BYTES) {
            productionAndStaging { singleValue { 100 * 1024 * 1024 } }
        }
    }
}
