package com.faire.vendor.dhl

import com.faire.core.misk.inject.KAbstractModule

object ShippingDhlModule : KAbstractModule() {
    override fun configure() {
        install(DhlJsonModule)
        install(DhlServiceModule)
    }
}
