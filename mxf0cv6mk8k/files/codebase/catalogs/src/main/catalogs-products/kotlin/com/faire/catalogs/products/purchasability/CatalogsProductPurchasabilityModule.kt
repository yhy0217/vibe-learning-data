package com.faire.catalogs.products.purchasability

import com.faire.catalogs.products.purchasability.service.BrandFirstPurchasableAtEventListener
import com.faire.catalogs.products.purchasability.service.ProductFirstPurchasableAtEventListener
import com.faire.catalogs.products.purchasability.service.ProductNotPurchasableEventListener
import com.faire.core.event.EventPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType.POST_INSERT
import org.hibernate.event.spi.EventType.POST_UPDATE

object CatalogsProductPurchasabilityModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<ProductNotPurchasableEvent>())
        install(EventPublisherModule.create<ProductInitialFirstPurchasableAtSetEvent>())

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<BrandFirstPurchasableAtEventListener>(POST_UPDATE, POST_INSERT)
                bindListener<ProductNotPurchasableEventListener>(POST_UPDATE)
                bindListener<ProductFirstPurchasableAtEventListener>(POST_UPDATE, POST_INSERT)
            }
        })
    }
}
