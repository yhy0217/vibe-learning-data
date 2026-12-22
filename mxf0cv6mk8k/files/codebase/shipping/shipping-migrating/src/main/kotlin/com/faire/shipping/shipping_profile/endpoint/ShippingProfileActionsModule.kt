package com.faire.shipping.shipping_profile.endpoint

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.shipping_profile.endpoint.ddp.ShippingProfileWebActionsModule
import com.faire.shipping.shipping_profile.endpoint.ups_dap.UpsDapTermsAction
import misk.web.WebActionModule

object ShippingProfileActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<UpsDapTermsAction>())
        install(ShippingProfileWebActionsModule)
    }
}
