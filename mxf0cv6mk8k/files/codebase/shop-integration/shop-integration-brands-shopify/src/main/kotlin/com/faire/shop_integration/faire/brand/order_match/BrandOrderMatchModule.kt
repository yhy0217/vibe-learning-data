package com.faire.shop_integration.faire.brand.order_match

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class BrandOrderMatchModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<CancelBrandOrderSyncAction>())
        install(WebActionModule.create<GetBrandOrderMatchDetailsAction>())
    }
}
