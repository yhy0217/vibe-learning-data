package com.faire.product

import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object ProductSharedAttributesListenerModule : HibernateModule() {
    override fun configureHibernate() {
        bindListener<RecordSharedAttributesChangeEventListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
    }
}
