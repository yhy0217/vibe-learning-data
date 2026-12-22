package com.faire.shipping.shipments.actions

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ShipmentsActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdvanceShipmentsRPCAction>())
        install(WebActionModule.create<CreateShipmentsRPCAction>())
        install(WebActionModule.create<UpdateShipmentsRPCAction>())
        install(WebActionModule.create<BuyAndCreateReturnShipmentsRPCAction>())
        install(WebActionModule.create<BuyAndCreateBuybackShipmentsRPCAction>())
        install(WebActionModule.create<FinalizeShipmentCostsRPCAction>())
        install(WebActionModule.create<GetShipmentMeasurementsRPCAction>())
        install(WebActionModule.create<ProcessReturnShipmentRPCAction>())
        install(WebActionModule.create<SetSendRemindersAction>())
        install(WebActionModule.create<UpdateShipmentTrackingRPCAction>())
        install(WebActionModule.create<CancelShipmentsRPCAction>())
        install(WebActionModule.create<CancelReturnShipmentsRPCAction>())
        install(WebActionModule.create<UpdateEndShipperAddressRPCAction>())
    }
}
