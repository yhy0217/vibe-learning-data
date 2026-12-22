package com.faire.shipments.actions.definitions.client

import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.proto.ShipmentEventData
import com.google.gson.Gson

/** Convert shipment event proto into [ShipmentEvent] for use in synchronous replication. */
fun ShipmentEventData.toShipmentEvent(): ShipmentEvent {
    return ShipmentEvent(
        token = token!!.toToken(),
        version = version ?: 0L,
        state = state!!,
        inTransitAt = inTransitAt?.toDateTime(),
        deliveredAt = deliveredAt?.toDateTime(),
    )
}

fun ShipmentEvent.toShipmentEventData(gson: Gson): ShipmentEventData {
    return ShipmentEventData(
        token = token.id,
        version = version,
        state = state,
        inTransitAt = inTransitAt?.millis,
        deliveredAt = deliveredAt?.millis,
        eventJson = gson.toJson(this),
    )
}
