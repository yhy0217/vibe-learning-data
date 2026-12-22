package com.faire.shipping.pickups.actions

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ScheduledPickupActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetOrCreateScheduledPickupRPCAction>())
        install(WebActionModule.create<GetPickupRateRPCAction>())
        install(WebActionModule.create<GetPickupScheduleOptionsRPCAction>())
        install(WebActionModule.create<GetUpcomingPickupRPCAction>())
        install(WebActionModule.create<CreatePickupRPCAction>())
        install(WebActionModule.create<CancelPickupRPCAction>())
        install(WebActionModule.create<GetPickupAvailabilityRPCAction>())
    }
}
