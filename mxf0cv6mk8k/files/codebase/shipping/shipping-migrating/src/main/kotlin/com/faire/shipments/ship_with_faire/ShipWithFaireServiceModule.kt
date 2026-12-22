package com.faire.shipments.ship_with_faire

import com.faire.core.misk.inject.KAbstractModule

object ShipWithFaireServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ShipWithFaireService>().to<RealShipWithFaireService>()
    }
}
