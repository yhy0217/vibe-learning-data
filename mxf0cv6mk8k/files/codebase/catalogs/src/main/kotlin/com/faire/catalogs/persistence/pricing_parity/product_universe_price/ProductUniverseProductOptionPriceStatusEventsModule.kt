package com.faire.catalogs.persistence.pricing_parity.product_universe_price

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceStatusChangeHibernateEventListener
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

internal object ProductUniverseProductOptionPriceStatusEventsModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductUniverseProductOptionPriceStatusChangeHibernateEventListener>(
                    EventType.POST_UPDATE,
                )
            }
        })
    }
}
