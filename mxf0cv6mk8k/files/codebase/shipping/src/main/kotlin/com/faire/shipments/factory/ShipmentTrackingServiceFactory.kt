package com.faire.shipments.factory

import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.ShipmentTrackingService

/**
 * Factory to get the shipment tracking service based on the shipment carrier.
 */
internal interface ShipmentTrackingServiceFactory {
    fun getShipmentTrackingService(shipmentCarrier: ShipmentCarrier?): ShipmentTrackingService?
}
