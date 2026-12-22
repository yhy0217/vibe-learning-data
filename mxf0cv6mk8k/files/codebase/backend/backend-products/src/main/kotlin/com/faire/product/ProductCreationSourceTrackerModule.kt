package com.faire.product

import com.faire.core.misk.inject.KAbstractModule

object ProductCreationSourceTrackerModule : KAbstractModule() {
    override fun configure() {
        bind<ProductCreationSourceTracker>().to<BackendProductCreationSourceTracker>()
    }
}
