package com.faire.shipments.factory

import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.FakeShipmentTrackingService
import com.faire.shipments.shipment_tracking.ShipmentTrackingService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FakeShipmentTrackingServiceFactory @Inject constructor(
    private val trackingService: FakeShipmentTrackingService,
) : ShipmentTrackingServiceFactory {
    override fun getShipmentTrackingService(shipmentCarrier: ShipmentCarrier?): ShipmentTrackingService {
        return trackingService
    }
}
