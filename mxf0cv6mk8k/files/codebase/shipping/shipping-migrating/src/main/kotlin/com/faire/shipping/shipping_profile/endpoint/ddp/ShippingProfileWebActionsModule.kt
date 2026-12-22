package com.faire.shipping.shipping_profile.endpoint.ddp

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ShippingProfileWebActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<BrandDdpWhitelistAdminAction>())
    }
}
