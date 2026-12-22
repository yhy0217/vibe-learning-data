package com.faire.carts.replication

import com.faire.carts.persistence.BackInStockNotificationQueries
import com.faire.carts.persistence.DbBackInStockSubscription
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.EVENTS)
@Singleton
internal class BackInStockSubscriptionEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbBackInStockSubscription, EventSubscriptionEvent>() {

    override fun getEntityOrNull(
        session: ReadSession,
        event: EventSubscriptionEvent,
    ): DbBackInStockSubscription? {
        return BackInStockNotificationQueries.getBackInStockNotificationForUserAndEventIdentifier(
            session = session,
            recipientIdentifier = event.recipientIdentifier,
            eventIdentifier = event.eventIdentifier,
        )
    }

    override fun shouldConsume(event: EventSubscriptionEvent): Boolean {
        if (event.eventType != EventSubscriptionType.BACK_IN_STOCK) return false
        return super.shouldConsume(event)
    }

    override fun consume(event: EventSubscriptionEvent) {
        if (!shouldConsume(event)) {
            return
        }

        transactor.callPrimary { session ->
            val dbExistingEntity = getEntityOrNull(session, event)
            // We need slightly different logic than the default since we want to collapse events so that
            // we only have the most recent subscription
            if (dbExistingEntity == null ||
                (event.createdAt == dbExistingEntity.createdAt && event.version > dbExistingEntity.sourceVersion) ||
                (event.createdAt > dbExistingEntity.createdAt)
            ) {
                val dbEntity = dbExistingEntity ?: createEntity(session, event)

                dbEntity.sourceVersion = event.version
                if (dbEntity is DbMigratingReplicatedEntity<*>) {
                    dbEntity.wasReplicated = true
                }

                syncDbEntities(session, dbEntity, event, isUpdate = dbExistingEntity != null)
            }
        }
    }
}
