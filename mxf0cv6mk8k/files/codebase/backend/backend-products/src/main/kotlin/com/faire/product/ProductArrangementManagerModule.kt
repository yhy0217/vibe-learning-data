package com.faire.product

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.inject.EntitiesModule

object ProductArrangementManagerModule : KAbstractModule() {
    override fun configure() {
        bind<ProductArrangementManager>().to<RealProductArrangementManager>()
        install(EntitiesModule(DbProductRelativePosition::class))
    }
}
