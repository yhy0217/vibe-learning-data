package com.faire.shipments

import com.faire.proto.data.ShipmentState
import org.joda.time.DateTime

/**
 * Whether this shipment may still be cancelled.
 *
 * Cancellation normally stops once the shipment has reached [ShipmentState.State.IN_TRANSIT] or later. A shipment
 * whose carrier never scanned the label can still be advanced by cost finalization, leaving it past `IN_TRANSIT`
 * with no `inTransitAt`; [allowShipmentsThatNeverShipped] lets an operator cancel that cohort while shipments that
 * physically moved, and anything already delivered or returned, stay uncancellable.
 */
fun ShipmentEvent.canBeCancelled(allowShipmentsThatNeverShipped: Boolean): Boolean =
    state.canBeCancelled(
        inTransitAt = inTransitAt,
        allowShipmentsThatNeverShipped = allowShipmentsThatNeverShipped,
    )

/**
 * Shared implementation of [ShipmentEvent.canBeCancelled] for the shipment types that cannot see each other:
 * `ShipmentEvent` here, and `DbShipmentReplicatedView` in shipping-migrating-persistence. Prefer the
 * `canBeCancelled` overload for the shipment at hand over calling this directly.
 */
fun ShipmentState.State.canBeCancelled(
    inTransitAt: DateTime?,
    allowShipmentsThatNeverShipped: Boolean,
): Boolean = when {
    !hasAlreadyBeen(ShipmentState.State.IN_TRANSIT) -> true
    !allowShipmentsThatNeverShipped -> false
    else -> inTransitAt == null && !hasAlreadyBeen(ShipmentState.State.DELIVERED)
}
