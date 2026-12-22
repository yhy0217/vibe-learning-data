package com.faire.shipments

import com.faire.proto.data.ShipmentState

/**
 * Shipments proceed in a single direction (NEW → IN_TRANSIT → SHIPMENT_COSTS_FINALIZED → DELIVERED,
 * with return-side states slotted in afterwards), so states can be ordered to determine whether
 * a transition has already happened.
 */
fun ShipmentState.State.hasAlreadyBeen(state: ShipmentState.State): Boolean =
    shipmentStateComparator.compare(this, state) >= 0

/**
 * True once shipment cost-finalization has run, i.e. the shipment has reached
 * `SHIPMENT_COSTS_FINALIZED` or any later state (`DELIVERED`, `IN_TRANSIT_RETURN`, `RETURNED`).
 */
fun ShipmentState.State.hasFinalizedCosts(): Boolean = when (this) {
    ShipmentState.State.STATE_UNKNOWN,
    ShipmentState.State.NEW,
    ShipmentState.State.IN_TRANSIT,
    -> false
    ShipmentState.State.SHIPMENT_COSTS_FINALIZED,
    ShipmentState.State.DELIVERED,
    ShipmentState.State.IN_TRANSIT_RETURN,
    ShipmentState.State.RETURNED,
    -> true
}

private val shipmentStateComparator = compareBy<ShipmentState.State> { state ->
    when (state) {
        ShipmentState.State.STATE_UNKNOWN -> 0
        ShipmentState.State.NEW -> 1
        ShipmentState.State.IN_TRANSIT -> 2
        ShipmentState.State.SHIPMENT_COSTS_FINALIZED -> 3
        ShipmentState.State.DELIVERED -> 4
        ShipmentState.State.IN_TRANSIT_RETURN -> 5
        ShipmentState.State.RETURNED -> 6
    }
}
