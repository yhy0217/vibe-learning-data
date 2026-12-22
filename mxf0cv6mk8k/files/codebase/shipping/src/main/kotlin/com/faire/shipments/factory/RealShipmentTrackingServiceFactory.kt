package com.faire.shipments.factory

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.ShipmentTrackingService
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Real implementation of [ShipmentTrackingServiceFactory].
 */

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RealShipmentTrackingServiceFactory @Inject constructor(
    private val shipmentTrackingServices: Map<ShipmentTrackingVendor, @JvmSuppressWildcards ShipmentTrackingService>,
) : ShipmentTrackingServiceFactory {
    override fun getShipmentTrackingService(shipmentCarrier: ShipmentCarrier?): ShipmentTrackingService? {
        val vendor = ShipmentTrackingVendorResolver.resolveVendor(shipmentCarrier)
        return shipmentTrackingServices[vendor]
    }
}
