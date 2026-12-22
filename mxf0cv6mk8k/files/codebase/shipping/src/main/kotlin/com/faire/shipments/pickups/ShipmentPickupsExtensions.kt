package com.faire.shipments.pickups

import com.faire.common.capitalizeWords
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint

internal fun PickupPoint.getDisplayName(): String {
    return this.name.replace("_", " ").capitalizeWords()
}
