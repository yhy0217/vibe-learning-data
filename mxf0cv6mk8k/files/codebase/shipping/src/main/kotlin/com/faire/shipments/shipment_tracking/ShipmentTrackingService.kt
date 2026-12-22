package com.faire.shipments.shipment_tracking

import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData

internal interface ShipmentTrackingService {
    fun getTracker(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker?

    fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        shipmentToken: String?,
    ): ShipmentTracker?

    fun getOrCreateTracker(
        shipmentTrackingData: ShipmentTrackingData,
    ): ShipmentTracker?

    fun getValidatedTrackingCode(trackingCode: String, carrier: ShipmentCarrier?): String?

    fun testTrackingCodes(trackingCodes: List<String>): List<String>
}
