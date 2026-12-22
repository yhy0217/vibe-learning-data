package com.faire.product

import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object ProductLifecycleStateChangeHibernateModule : HibernateModule() {
    override fun configureHibernate() {
        bindListener<ProductLifecycleStateChangeHibernateEventListener>(EventType.PRE_UPDATE, EventType.POST_UPDATE)
    }
}
