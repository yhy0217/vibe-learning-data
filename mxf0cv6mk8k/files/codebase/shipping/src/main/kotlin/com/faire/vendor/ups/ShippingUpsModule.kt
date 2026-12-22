package com.faire.vendor.ups

import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.ups.modules.UpsJsonModule
import com.faire.vendor.ups.modules.UpsServiceModule
import com.faire.vendor.ups.modules.UpsSftpModule

object ShippingUpsModule : KAbstractModule() {
    override fun configure() {
        install(UpsJsonModule)
        install(UpsServiceModule)
        install(UpsSftpModule)
    }
}
