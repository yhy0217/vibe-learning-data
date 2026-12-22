package com.faire.shipments.pickups

import com.faire.core.misk.inject.KAbstractModule

internal object ScheduledPickupServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ScheduledPickupService>().to<RealScheduledPickupService>()
    }
}
