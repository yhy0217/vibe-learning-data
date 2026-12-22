package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.shipbob.FakeCoreShipbobModule
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobServiceApi

object FakeShippingCoreShipbobModule : KAbstractModule() {
    override fun configure() {
        install(FakeCoreShipbobModule)
        bind<ShipbobServiceApi>().annotatedWith<WithShipbobLongTimeout>().to<FakeShipbobServiceApi>()
    }
}
