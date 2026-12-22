package com.faire.fulfillment.staging_simulation.admin

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object FulfillmentStagingSimulationAdminModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<SimulateFulfillmentInventorySyncAdminAction>())
        install(WebActionModule.create<SimulateFulfillmentShipmentAdminAction>())
        install(WebActionModule.create<SimulateInboundShipmentAdminAction>())
    }
}
