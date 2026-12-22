package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDiscrepancyResolver
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQuantities
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.ARRIVED
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.ARRIVED_AT_HUB
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.AWAITING
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.CANCELLED
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.COMPLETED
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.INTERNAL_TRANSFER
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.PARTIALLY_ARRIVED
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.PARTIALLY_ARRIVED_AT_HUB
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.PROCESSING
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus.PROCESSING_AT_HUB

/**
 * Only the `Completed` branch reads [items]: a shipment still in flight almost always has quantity mismatches
 * because it has not finished being received.
 */
internal fun ShipbobReceivingStatus.toInboundShipmentStatus(
    items: List<FulfillmentInboundShipmentItemQuantities>,
): Status = when (this) {
    AWAITING -> Status.AWAITING
    ARRIVED, PARTIALLY_ARRIVED, ARRIVED_AT_HUB, PARTIALLY_ARRIVED_AT_HUB -> Status.ARRIVED
    PROCESSING, PROCESSING_AT_HUB, INTERNAL_TRANSFER -> Status.RECEIVING
    COMPLETED -> if (FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(items)) {
        Status.COMPLETED_WITH_DISCREPANCIES
    } else {
        Status.COMPLETED_WITHOUT_DISCREPANCIES
    }
    CANCELLED -> Status.CANCELLED
}

internal val ShipbobReceivingStatus.isTerminal: Boolean
    get() = when (this) {
        COMPLETED, CANCELLED -> true
        AWAITING,
        ARRIVED,
        PARTIALLY_ARRIVED,
        ARRIVED_AT_HUB,
        PARTIALLY_ARRIVED_AT_HUB,
        PROCESSING,
        PROCESSING_AT_HUB,
        INTERNAL_TRANSFER,
        -> false
    }
