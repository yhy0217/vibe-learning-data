package com.faire.shipments.service

import com.faire.core.misk.inject.KAbstractModule

object ShippingCarrierOptionsServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ShippingCarrierOptionsService>().to<RealShippingCarrierOptionsService>()
    }
}
