package com.faire.shipments.ship_with_faire

import com.faire.core.misk.inject.KAbstractModule

object ShipWithFaireAvailabilityServicesOverrideServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ShipWithFaireAvailabilityServicesOverrideService>().to<RealShipWithFaireAvailabilityServicesOverrideService>()
    }
}
