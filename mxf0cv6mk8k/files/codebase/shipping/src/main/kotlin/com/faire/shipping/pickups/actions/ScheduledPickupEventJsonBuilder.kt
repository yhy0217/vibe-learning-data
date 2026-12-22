package com.faire.shipping.pickups.actions

import com.faire.common.Token
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.SyncReplicationFactory
import com.faire.persistence.Transactor
import com.faire.shipments.ScheduledPickupQueries
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ScheduledPickupEventJsonBuilder @Inject constructor(
    private val transactor: Transactor,
    private val syncReplicationFactory: SyncReplicationFactory,
    private val gson: Gson,
) {
    fun build(scheduledPickupToken: Token<SCHEDULED_PICKUP>?): String? {
        if (scheduledPickupToken == null) return null
        return runCatching {
            val replicationEvent = transactor.callPrimary { session ->
                ScheduledPickupQueries.findByTokenOrNull(session, scheduledPickupToken)
                    ?.let { dbScheduledPickup -> syncReplicationFactory.buildReplicationEvent(session, dbScheduledPickup) }
            } ?: return null
            gson.toJson(syncReplicationFactory.applyAndGetEvent(replicationEvent))
        }.onFailure { throwable ->
            logger.warn(
                throwable = throwable,
                message = "Failed to build scheduled pickup replication event",
                metadata = mapOf("scheduledPickupToken" to scheduledPickupToken),
            )
        }.getOrNull()
    }
}
