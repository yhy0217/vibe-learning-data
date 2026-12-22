package com.faire.settings

import com.faire.product.purchasability.ApparelCollectionExtensionSettings
import com.faire.product.purchasability.ApparelCollectionExtensionSettings.PBC_COLLECTION_MAX_PRODUCTS_230201
import com.faire.settings.configuration.SettingConfigurationModule

internal object ApparelCollectionExtensionConfigurationModule :
    SettingConfigurationModule(ApparelCollectionExtensionSettings) {
    override fun configureValues() {
        setting(PBC_COLLECTION_MAX_PRODUCTS_230201) {
            staging {
                singleValue { 80 }
            }
            production {
                singleValue { 80 }
            }
        }
    }
}
