package com.faire.shipping.trackers.actions

import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.toShipmentTrackingCarrier

/**
 * Decides whether a shipment's saved tracking validity still answers a new request to validate it, so the request
 * can skip EasyPost. It does when the request names a carrier we recognize, the tracking code and carrier are
 * unchanged, and the saved result is settled. Errors that may clear on a retry are validated again, and so is a
 * request whose carrier we can't recognize, since the saved row can't tell one unrecognized carrier name from another.
 */
internal object ShipmentTrackingValidityReusePolicy {
    private val SETTLED_RESULTS = setOf(
        ShipmentTrackingValidity.VALID,
        ShipmentTrackingValidity.UNRECOGNIZED_CARRIER,
        ShipmentTrackingValidity.INVALID_TRACKING_CODE,
    )

    fun canReuse(
        savedTrackingCode: String,
        savedCarrier: ShipmentTrackingCarrier,
        savedResult: ShipmentTrackingValidity,
        trackingCode: String,
        carrier: ShipmentCarrier?,
    ): Boolean {
        val requestedCarrier = carrier?.toShipmentTrackingCarrier() ?: return false
        return savedResult in SETTLED_RESULTS &&
            savedTrackingCode == trackingCode &&
            savedCarrier == requestedCarrier
    }
}
