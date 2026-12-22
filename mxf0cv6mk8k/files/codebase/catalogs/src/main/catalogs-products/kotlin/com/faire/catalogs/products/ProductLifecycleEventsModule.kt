package com.faire.catalogs.products

import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.catalogs.products.service.ProductLifecycleStateChangeHibernateEventListener
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

internal object ProductLifecycleEventsModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductLifecycleStateChangeHibernateEventListener>(
                    EventType.PRE_UPDATE,
                    EventType.POST_UPDATE,
                )
            }
        })

        // Bind an empty set to ensure listener can be injected
        bindSet<CatalogsProductLifecycleStateChangeListener>()
    }
}
