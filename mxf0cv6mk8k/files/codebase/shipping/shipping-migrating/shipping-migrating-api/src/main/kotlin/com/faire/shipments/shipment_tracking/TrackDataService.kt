package com.faire.shipments.shipment_tracking

import com.faire.proto.data.Address
import com.faire.proto.data.Shipment
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.Weight

interface TrackDataService {
    fun fetchTrackedData(shipments: List<Shipment>): List<TrackedData>

    companion object {
        class TrackedData(
            val shipment: Shipment,
            val service: String?,
            val dimension: Dimension?,
            val weight: Weight,
            val shipFromAddress: Address?,
            val trackingCodeHasAssociatedShipments: Boolean?,
        )
    }
}
