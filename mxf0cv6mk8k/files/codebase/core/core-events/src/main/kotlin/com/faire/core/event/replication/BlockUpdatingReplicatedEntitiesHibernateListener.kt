package com.faire.core.event.replication

import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PreInsertEvent
import org.hibernate.event.spi.PreInsertEventListener
import org.hibernate.event.spi.PreUpdateEvent
import org.hibernate.event.spi.PreUpdateEventListener

// Hibernate contract for pre- listeners is confusing. True means "veto" and false means "continue"
private const val CONTINUE_WITH_TRANSACTION = false

/**
 * This listener is used to prevent writes to replicated entities outside of event consumers.
 * This is useful for service migrations where you want to identify shared code that writes to
 * entities that are not migrating to a new service.
 *
 * if you are installing this in a multi-service for the first time, consider whether to throw or log in prod
 * this can be configured via THROW_ON_REPLICATED_ENTITY_WRITE. If you are not sure, it is safer to disable
 * throwing in prod and allow throws to happen in staging only.
 */
@TagProductArea(ProductArea.EVENTS)
@Singleton
internal class BlockUpdatingReplicatedEntitiesHibernateListener @Inject constructor(
    private val replicatedEntityWriteEnforcer: RealReplicatedEntityWriteEnforcer,
    private val transactionManager: TransactionManager,
) : PreUpdateEventListener,
    PreInsertEventListener {

    override fun onPreUpdate(event: PreUpdateEvent): Boolean {
        checkEntityForWritesToReplicatingEntity(event.entity)
        return CONTINUE_WITH_TRANSACTION
    }

    override fun onPreInsert(event: PreInsertEvent): Boolean {
        checkEntityForWritesToReplicatingEntity(event.entity)
        return CONTINUE_WITH_TRANSACTION
    }

    private fun checkEntityForWritesToReplicatingEntity(entity: Any?) {
        // we only want to block replicated entities
        entity as? DbReplicatedEntity<*> ?: return

        val session = checkNotNull(transactionManager.joinReadOnly()) { "Not in transaction" }
        replicatedEntityWriteEnforcer.enforceWritesFromEventConsumers(session, entity)
    }
}
