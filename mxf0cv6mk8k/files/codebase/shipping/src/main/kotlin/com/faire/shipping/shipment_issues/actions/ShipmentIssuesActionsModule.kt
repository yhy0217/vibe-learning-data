package com.faire.shipping.shipment_issues.actions

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ShipmentIssuesActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<DismissShipmentIssuesRPCAction>())
    }
}
