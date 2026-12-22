package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.products.search.listeners.service.CatalogBrandProductSearchIndexEventListener
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object BrandProductSearchEventListenersModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<CatalogBrandProductSearchIndexEventListener>(
                    EventType.POST_DELETE,
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })
    }
}
