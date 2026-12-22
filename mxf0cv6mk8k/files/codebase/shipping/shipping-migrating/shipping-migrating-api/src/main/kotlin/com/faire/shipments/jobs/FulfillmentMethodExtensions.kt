package com.faire.shipments.jobs

import com.faire.core.env.Env
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.proto.data.Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT
import com.faire.proto.data.Shipment.FulfillmentMethod.FULFILLED_BY_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.shipments.jobs.UpdateOrderShipmentJob.Companion.UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
import com.faire.vendor.easypost.shipment_tracking.StagingTrackerStatusKeywords

/**
 * Defines which fulfillment methods require a grace period before tracker creation.
 *
 * Usually an order transitions to SHIPPED when a shipment is detected as in-transit,
 * which blocks shipment edits by customers. Fulfillment methods that return `true` have
 * a grace period for customers to edit shipment information after they fulfill an order.
 * In this case, tracker creation is delayed so the tracking state check happens later.
 *
 * FULFILLED_BY_FAIRE needs a delayed create to give carriers time to register the
 * tracking number after ShipBob generates the label.
 * https://github.com/Faire/backend/pull/236067
 */
fun FulfillmentMethod.hasDelayedCreateUpdate(): Boolean {
    return when (this) {
        FULFILLMENT_METHOD_UNKNOWN,
        SHIP_WITH_FAIRE,
        -> false
        SHIP_ON_YOUR_OWN,
        AUTO_REIMBURSEMENT,
        THIRD_PARTY_BILLING,
        FULFILLED_BY_FAIRE,
        -> true
    }
}

fun FulfillmentMethod.trackerRefreshDelayHours(env: Env, trackingCode: String?): Int {
    return if (hasDelayedCreateUpdate() && !StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env, trackingCode)) {
        UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
    } else {
        0
    }
}

/**
 * Whether the brand pays the carrier itself: parcel or pallet ship on your own, or auto-reimbursement.
 * These shipments carry a brand-reported cost, and an edit to the shipment can change the cost Faire
 * settles on. For every other method Faire pays the carrier, so the cost is carrier-sourced and a
 * brand-supplied amount is not authoritative.
 */
fun FulfillmentMethod.isFulfilledByBrand(): Boolean = when (this) {
    SHIP_ON_YOUR_OWN,
    AUTO_REIMBURSEMENT,
    -> true
    FULFILLMENT_METHOD_UNKNOWN,
    SHIP_WITH_FAIRE,
    THIRD_PARTY_BILLING,
    FULFILLED_BY_FAIRE,
    -> false
}

fun FulfillmentMethod.waitsOnCarrierData(): Boolean = when (this) {
    AUTO_REIMBURSEMENT,
    THIRD_PARTY_BILLING,
    -> true
    FULFILLMENT_METHOD_UNKNOWN,
    SHIP_ON_YOUR_OWN,
    SHIP_WITH_FAIRE,
    FULFILLED_BY_FAIRE,
    -> false
}
