package com.faire.core.event

import com.faire.persistence.DbEntity
import com.faire.persistence.TransactionManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class PublishableEntityChangeEventListener @Inject internal constructor(
    private val publishingSupport: EntityChangedEventPublishingSupport,
    private val transactionManager: TransactionManager,
) : PostUpdateEventListener, PostInsertEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        maybePublishEntityChangedEventJob(event.entity, event.persister, event.state)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        maybePublishEntityChangedEventJob(event.entity, event.persister, event.state)
    }

    private fun maybePublishEntityChangedEventJob(entity: Any?, persister: EntityPersister, state: Array<*>) {
        if (entity !is PublishableEntity<*> || entity !is DbEntity) {
            return
        }

        val transactor = checkNotNull(transactionManager.getCurrentTransactor()) {
            "PublishableEntityChangeEventListener requires an active transaction"
        }
        val session = checkNotNull(transactor.joinReadWrite()) {
            "PublishableEntityChangeEventListener requires a write session"
        }

        val prepared = publishingSupport.build(
            session = session,
            entity = entity,
            persister = persister,
            state = state,
            transactor = transactor,
        ) ?: return

        publishingSupport.publish(
            session = session,
            prepared = prepared,
            transactor = transactor,
        )
    }
}
