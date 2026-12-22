package com.faire.core.event.replication

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object BlockUpdatingReplicatedEntitiesModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<BlockUpdatingReplicatedEntitiesHibernateListener>(
                    EventType.PRE_UPDATE,
                    EventType.PRE_INSERT,
                )
            }
        })
    }
}
