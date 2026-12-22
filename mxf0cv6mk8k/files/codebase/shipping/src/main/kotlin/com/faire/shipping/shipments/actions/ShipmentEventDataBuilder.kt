package com.faire.shipping.shipments.actions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CerGerSyncEvent
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SyncReplicationFactory
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentEventData
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentEventDataBuilder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val syncReplicationFactory: SyncReplicationFactory,
    private val gson: Gson,
) {
    fun buildReplicationEvents(
        session: WriteSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): List<CerGerSyncEvent<ShipmentEvent>> {
        if (shipmentTokens.isEmpty()) return listOf()

        session.flush()
        return ShippingShipmentQueries.findAllByTokens(session = session, tokens = shipmentTokens.distinct())
            .map { syncReplicationFactory.buildReplicationEvent(session, it) }
    }

    fun applyReplicationEvents(
        events: List<ShipmentEvent>,
        replicationEvents: List<CerGerSyncEvent<ShipmentEvent>>,
    ): List<ShipmentEvent> {
        val replicatedEventsByToken = replicationEvents
            .map { syncReplicationFactory.applyAndGetEvent(it) }
            .associateBy { it.token }
        return events.map { replicatedEventsByToken.getValue(it.token) }
    }

    fun loadReplicatedEvents(events: List<ShipmentEvent>): List<ShipmentEvent> {
        if (events.isEmpty()) return listOf()

        val replicationEvents = transactor.callPrimary { session ->
            buildReplicationEvents(session, events.map { it.token })
        }
        return applyReplicationEvents(events, replicationEvents)
    }

    fun toShipmentEventData(
        events: List<ShipmentEvent>,
        replicationEvents: List<CerGerSyncEvent<ShipmentEvent>>,
    ): List<ShipmentEventData> {
        return applyReplicationEvents(events, replicationEvents).map { it.toShipmentEventData(gson) }
    }

    fun loadShipmentEventData(events: List<ShipmentEvent>): List<ShipmentEventData> {
        return loadReplicatedEvents(events).map { it.toShipmentEventData(gson) }
    }
}
