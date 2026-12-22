package com.faire.shipments.insurance

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.insurance.actions.InsuranceActionsModule

/**
 * Wires shipment insurance, which runs on the `@CrdbDefaultCustom` transactor. Installed from `ShippingCommonCrdbModule`
 * so only injectors that bind that transactor build it.
 */
internal object ShipmentInsuranceModule : KAbstractModule() {
    override fun configure() {
        bind<ShipmentInsuranceService>().to<RealShipmentInsuranceService>()
        install(InsuranceActionsModule)
    }
}
