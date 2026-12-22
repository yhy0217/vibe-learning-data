package com.faire.layout.replication

import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BackInStockSubscriptionQueries
import com.faire.layout.persistence.DbBackInStockSubscription
import com.faire.layout.persistence.DbBackInStockSubscription.BackInStockSubscriptionId
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val BY_RECENCY = compareBy<Pair<DateTime, Long>>({ it.first }, { it.second })

private val EventSubscriptionEvent.recency: Pair<DateTime, Long>
    get() = createdAt to version

private val DbBackInStockSubscription.recency: Pair<DateTime, Long>
    get() = createdAt to sourceVersion

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BackInStockSubscriptionEventConsumer @Inject internal constructor() :
    BatchReplicatedEntityEventConsumer<DbBackInStockSubscription, EventSubscriptionEvent, BackInStockSubscriptionId>() {
    override fun shouldConsume(event: EventSubscriptionEvent): Boolean {
        return event.eventType == EventSubscriptionType.BACK_IN_STOCK && super.shouldConsume(event)
    }

    override fun toEntityKey(event: EventSubscriptionEvent): BackInStockSubscriptionId {
        return BackInStockSubscriptionId(
            eventIdentifier = event.eventIdentifier,
            recipientIdentifier = event.recipientIdentifier,
        )
    }

    override fun groupBatches(
        events: Map<BackInStockSubscriptionId, EventSubscriptionEvent>,
    ): Iterable<Map<BackInStockSubscriptionId, EventSubscriptionEvent>> {
        return events.entries
            .groupBy({ it.key.recipientIdentifier }, { it.toPair() })
            .values
            .map { it.toMap() }
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BackInStockSubscriptionId>,
    ): Map<BackInStockSubscriptionId, DbBackInStockSubscription> {
        return BackInStockSubscriptionQueries.getSubscriptions(
            session = session,
            recipientIdentifier = entityKeys.first().recipientIdentifier,
            eventIdentifiers = entityKeys.map { it.eventIdentifier },
        ).associateBy { it.cid }
    }

    override fun pickWinner(events: List<EventSubscriptionEvent>): EventSubscriptionEvent {
        return events.maxWith(compareBy(BY_RECENCY) { it.recency })
    }

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbBackInStockSubscription?,
        event: EventSubscriptionEvent,
    ): DbBackInStockSubscription? {
        if (dbExistingEntity != null && BY_RECENCY.compare(event.recency, dbExistingEntity.recency) < 0) return null

        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }
}
