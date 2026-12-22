package com.faire.core.event.e2e

import com.faire.core.misk.inject.KAbstractModule

object LocalInternalE2EEventsClientModule : KAbstractModule() {
    override fun configure() {
        bind<InternalE2EEventsClient>().to<LocalInternalE2EEventsClient>()
    }
}
