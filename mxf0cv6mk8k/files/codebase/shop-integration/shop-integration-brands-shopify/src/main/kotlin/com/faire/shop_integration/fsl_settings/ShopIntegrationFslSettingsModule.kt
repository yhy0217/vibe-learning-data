package com.faire.shop_integration.fsl_settings

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class ShopIntegrationFslSettingsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShopifyFslSettingsAction>())
        install(WebActionModule.create<BatchAssignShopifyFslSettingAction>())
    }
}
