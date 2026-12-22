package com.faire.shipments.shipment_tracking

import com.faire.proto.shipping.api.ShipmentTracker

/**
 * Persists vendor-provided [ShipmentTracker]s against a shipment.
 */
internal interface ShipmentTrackerWriter {
    fun saveTracker(
        shipmentTracker: ShipmentTracker?,
        trackingCode: String,
        shipmentToken: String?,
    )
}
