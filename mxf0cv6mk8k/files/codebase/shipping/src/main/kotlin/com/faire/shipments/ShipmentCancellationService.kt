package com.faire.shipments

import com.faire.api.requireRequest
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShipmentCancellationService @Inject internal constructor(
    private val clock: Clock,
) {
    fun cancelShipments(
        session: WriteSession,
        shipments: List<DbShippingShipment>,
        allowShipmentsThatNeverShipped: Boolean = false,
    ) {
        requireRequest(shipments.all { it.canBeCancelled(allowShipmentsThatNeverShipped) }) {
            "Shipment is in transit, cancellation is no longer allowed"
        }

        val cancelledAt = clock.currentDateTime()
        for (shipment in shipments) {
            shipment.cancelledAt = cancelledAt
            session.update(shipment)
        }
    }
}
