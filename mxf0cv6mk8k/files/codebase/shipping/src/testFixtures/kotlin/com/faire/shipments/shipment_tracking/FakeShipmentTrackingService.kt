package com.faire.shipments.shipment_tracking

import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val TEST_TRACKING_CODES = setOf(
    "EZ1000000001",
    "EZ2000000002",
    "EZ3000000003",
    "EZ4000000004",
    "EZ5000000005",
    "EZ6000000006",
    "EZ7000000007",
)

@Singleton
internal class FakeShipmentTrackingService @Inject constructor() : ShipmentTrackingService {
    override fun testTrackingCodes(trackingCodes: List<String>): List<String> {
        return trackingCodes.filter { it in TEST_TRACKING_CODES }
    }

    override fun getTracker(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker? = null

    override fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        shipmentToken: String?,
    ): ShipmentTracker? = null

    override fun getOrCreateTracker(shipmentTrackingData: ShipmentTrackingData): ShipmentTracker? = null

    override fun getValidatedTrackingCode(trackingCode: String, carrier: ShipmentCarrier?): String? = null
}
