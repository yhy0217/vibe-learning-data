package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.fromJsonSafe
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentCancelIssue
import com.google.gson.Gson

private const val SHIPPING_LABELS_GENERATED_MESSAGE = "Shipping labels already generated"
private const val LINKED_TO_UROS_MESSAGE = "linked to one or more UROs"
private const val RECEIVING_ALREADY_INITIATED_MESSAGE = "receiving process has already been initiated"
private const val BOXES_ALREADY_PROCESSING_MESSAGE = "have already begun processing"
private const val SITE_MOVE_MESSAGE = "created by a site move"
private const val INTERNAL_TRANSFER_MESSAGE = "internal inventory transfer"
private const val GENERIC_CANCEL_FAILURE_MESSAGE = "Unable to cancel the receiving order"

@TagProductArea(ProductArea.SHIPBOB)
internal object ShipbobCancelErrorMapper {
    fun toCancelIssue(body: String?, gson: Gson): FulfillmentInboundShipmentCancelIssue? =
        body?.let { gson.fromJsonSafe<Map<String, List<String>>>(it) }
            .orEmpty()
            .values
            .asSequence()
            .flatten()
            .firstNotNullOfOrNull(::toCancelIssue)

    private fun toCancelIssue(message: String): FulfillmentInboundShipmentCancelIssue? = when {
        message.contains(SHIPPING_LABELS_GENERATED_MESSAGE) -> FulfillmentInboundShipmentCancelIssue.SHIPPING_LABELS_PURCHASED
        message.contains(LINKED_TO_UROS_MESSAGE) -> FulfillmentInboundShipmentCancelIssue.LINKED_TO_RECEIVING_ORDER
        message.contains(RECEIVING_ALREADY_INITIATED_MESSAGE) ||
            message.contains(BOXES_ALREADY_PROCESSING_MESSAGE) -> FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE
        message.contains(SITE_MOVE_MESSAGE) ||
            message.contains(INTERNAL_TRANSFER_MESSAGE) ||
            message.contains(GENERIC_CANCEL_FAILURE_MESSAGE) -> FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT
        else -> null
    }
}
