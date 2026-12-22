package com.faire.layout

import com.faire.layout.LayoutProductPromoMessagesSettings.ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727
import com.faire.settings.configuration.SettingConfigurationModule

internal object LayoutProductPromoMessagesSettingConfigurationModule :
    SettingConfigurationModule(LayoutProductPromoMessagesSettings) {
    override fun configureValues() {
        setting(ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727) {
            staging { singleValue { true } }
            production { singleValue { true } }
        }
    }
}
