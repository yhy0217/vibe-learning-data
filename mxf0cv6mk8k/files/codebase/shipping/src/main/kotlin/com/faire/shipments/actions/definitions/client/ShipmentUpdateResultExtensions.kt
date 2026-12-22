package com.faire.shipments.actions.definitions.client

import com.faire.shipments.factory.ShipmentEntityWriter.ShipmentUpdateResult
import com.faire.shipping.proto.UpdateShipmentsRpcResponse
import com.google.gson.Gson

internal fun List<ShipmentUpdateResult>.toUpdateShipmentsRpcResponse(gson: Gson): UpdateShipmentsRpcResponse {
    return UpdateShipmentsRpcResponse(
        shipmentEvents = map { it.event.toShipmentEventData(gson) },
        shipmentsWithNewMeasurements = filter { it.wroteNewMeasurements }.map { it.event.token.id },
    )
}
