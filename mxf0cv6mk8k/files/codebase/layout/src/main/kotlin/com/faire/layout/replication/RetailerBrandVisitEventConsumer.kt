package com.faire.layout.replication

import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandVisit
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.retailers.RetailerBrandVisitEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@Singleton
internal class RetailerBrandVisitEventConsumer @Inject constructor(
    private val transactor: Transactor,
) : BatchEventConsumer<RetailerBrandVisitEvent> {
    override fun consumeBatch(events: List<RetailerBrandVisitEvent>) {
        // We only care about the latest event for each key.
        val eventsById = events
            .groupBy { DbRetailerBrandVisit.DbRetailerBrandVisitId(it.retailerToken, it.brandToken) }
            .mapValues { (_, events) -> events.maxBy { it.visitedAt } }
            .toMutableMap()

        transactor.callPrimary { session ->
            val entities = session.get(
                clazz = DbRetailerBrandVisit::class.java,
                primaryKeys = eventsById.keys,
            )
            for (entity in entities) {
                // Remove the event from map to update existing entity.
                val event = eventsById.remove(entity.cid)!!
                if (entity.lastVisitedAt < event.visitedAt) {
                    entity.sync(event)
                    session.update(entity)
                }
            }

            // Create entities for all the events left in the map.
            for (event in eventsById.values) {
                session.save(DbRetailerBrandVisit(event))
            }
        }
    }
}
