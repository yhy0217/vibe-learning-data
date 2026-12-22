package com.faire.carts.brand_cart_details

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

internal object CartItemBrandCartDetailsEventListenerModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<CartItemBrandCartDetailsEventListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })
    }
}
