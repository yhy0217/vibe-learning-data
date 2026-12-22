package com.faire.shipments.shipment_tracking.extensions

import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.shipments.ShipmentCarrier

fun List<ThirdPartyBillingProfile>.hasShipmentCarrier(shipmentCarrier: ShipmentCarrier): Boolean {
    return any { ShipmentCarrier.carrierFromString(it.carrier) == shipmentCarrier }
}
