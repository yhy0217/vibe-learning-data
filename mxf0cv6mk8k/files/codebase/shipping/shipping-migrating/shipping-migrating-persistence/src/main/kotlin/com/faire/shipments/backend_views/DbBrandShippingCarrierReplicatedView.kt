package com.faire.shipments.backend_views

import com.faire.persistence.DbEntity
import com.faire.shipments.ShipmentCarrier

/**
 * Shared interface for viewing the brand_shipping_carriers table between services.
 */
interface DbBrandShippingCarrierReplicatedView : DbEntity {
    val shipmentCarrier: ShipmentCarrier
}
