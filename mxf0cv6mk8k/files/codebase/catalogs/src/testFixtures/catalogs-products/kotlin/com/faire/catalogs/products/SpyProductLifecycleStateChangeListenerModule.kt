package com.faire.catalogs.products

import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.misk.inject.KAbstractModule

internal object SpyProductLifecycleStateChangeListenerModule : KAbstractModule() {
    override fun configure() {
        bindSet<CatalogsProductLifecycleStateChangeListener> {
            to<SpyProductLifecycleStateChangeListener>()
        }
    }
}
