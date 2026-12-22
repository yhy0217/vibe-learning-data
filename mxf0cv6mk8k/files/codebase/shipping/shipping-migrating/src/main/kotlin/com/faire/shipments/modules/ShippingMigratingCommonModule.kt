package com.faire.shipments.modules

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DatabaseSelectorModule
import com.faire.shipments.cost.ShippingCostExplainerModule
import com.faire.shipments.events.ShippingMigratingEventsModule
import com.faire.shipments.events.ShippingMigratingWriteEnforcementModule
import com.faire.shipments.service.RealShippingOptionsService
import com.faire.shipments.service.ShippingCarrierOptionsServiceModule
import com.faire.shipments.service.ShippingOptionsService
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideServiceModule
import com.faire.third_party_billing.ThirdPartyBillingProfileServiceModule

object ShippingMigratingCommonModule : KAbstractModule() {
    override fun configure() {
        install(DatabaseSelectorModule())
        install(ShippingCostExplainerModule)
        install(ShippingMigratingEventsModule)
        install(ShippingMigratingJobsModule)
        install(ShippingMigratingWriteEnforcementModule)
        install(ShipWithFaireAvailabilityServicesOverrideServiceModule)

        bind<ShippingOptionsService>().to<RealShippingOptionsService>()
        install(ShippingCarrierOptionsServiceModule)
        install(ThirdPartyBillingProfileServiceModule)
    }
}
