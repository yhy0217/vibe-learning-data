package com.faire.shipments.insurance.actions

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object InsuranceActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShipmentInsuranceRateRPCAction>())
        install(WebActionModule.create<BuyShipmentInsuranceRPCAction>())
    }
}
