package com.faire.layout.replication

import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbOrderMinimumOverride
import com.faire.layout.persistence.OrderMinimumOverrideQueries
import com.faire.layout.sessions.LayoutRetailerMinimumOverrideCache
import com.faire.orders.events.OrderMinimumOverrideEvent
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderMinimumOverrideEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val retailerMinimumOverrideCache: LayoutRetailerMinimumOverrideCache,
) : SingleEventConsumer<OrderMinimumOverrideEvent> {
    override fun consume(event: OrderMinimumOverrideEvent) {
        transactor.callPrimary { session ->
            val dbExistingOverride = OrderMinimumOverrideQueries.getOrNull(
                session = session,
                retailerToken = event.retailerToken,
                brandToken = event.brandToken,
            )

            if (dbExistingOverride != null && dbExistingOverride.createdAt < event.createdAt) {
                dbExistingOverride.createdAt = event.createdAt
            } else if (dbExistingOverride == null) {
                DbOrderMinimumOverride.Factory.insert(session, event)
            }
            retailerMinimumOverrideCache.invalidate(setOf(event.retailerToken))
        }
    }
}
