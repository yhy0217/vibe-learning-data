package com.faire.shipments.shipment_updates

import com.faire.persistence.WriteSession
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.ShipmentToAdvance
import org.joda.time.DateTime

internal interface ShipmentAdvancer {
    fun advanceToCostsFinalized(
        session: WriteSession,
        shipment: DbShippingShipment,
    )

    fun advanceToInTransit(
        session: WriteSession,
        shipment: DbShippingShipment,
        inTransitAt: DateTime,
    )

    fun advanceToDelivered(
        session: WriteSession,
        shipment: DbShippingShipment,
        deliveredAt: DateTime,
    )

    /**
     * Dispatches [shipmentToAdvance] to the matching transition method based on its
     * `targetState`. Only `SHIPMENT_COSTS_FINALIZED`, `IN_TRANSIT`, and `DELIVERED`
     * are supported; `IN_TRANSIT` and `DELIVERED` require `timestampMillis` to be
     * set.
     */
    fun advance(
        session: WriteSession,
        shipment: DbShippingShipment,
        shipmentToAdvance: ShipmentToAdvance,
    )
}
