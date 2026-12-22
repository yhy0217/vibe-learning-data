package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracker-simulation metadata that cannot ride the replicated tracker events: when each shipment
 * was created (anchoring elapsed-time tracker progression) and per-shipment delivery-ETA overrides.
 */
@Singleton
class FakeShipmentTrackerAnchors @Inject internal constructor() : ResettableFake {
    private val shipmentCreatedAt = ConcurrentHashMap<Token<SHIPMENT>, DateTime>()
    private val deliveryEtaOverrides = ConcurrentHashMap<Token<SHIPMENT>, DateTime>()

    fun recordShipmentCreated(shipmentToken: Token<SHIPMENT>, createdAt: DateTime) {
        shipmentCreatedAt.putIfAbsent(shipmentToken, createdAt)
    }

    fun shipmentCreatedAtOrNull(shipmentToken: Token<SHIPMENT>): DateTime? = shipmentCreatedAt[shipmentToken]

    /**
     * Anchor for shipments not created through the fake servers (e.g. the legacy in-process SWF buy
     * path): the first poll stands in for the creation time.
     */
    fun getOrRecordShipmentCreated(shipmentToken: Token<SHIPMENT>, now: DateTime): DateTime =
        shipmentCreatedAt.getOrPut(shipmentToken) { now }

    fun setDeliveryEta(shipmentToken: Token<SHIPMENT>, deliveryEtaAt: DateTime) {
        deliveryEtaOverrides[shipmentToken] = deliveryEtaAt
    }

    fun deliveryEtaOrNull(shipmentToken: Token<SHIPMENT>): DateTime? = deliveryEtaOverrides[shipmentToken]

    override fun reset() {
        shipmentCreatedAt.clear()
        deliveryEtaOverrides.clear()
    }
}
