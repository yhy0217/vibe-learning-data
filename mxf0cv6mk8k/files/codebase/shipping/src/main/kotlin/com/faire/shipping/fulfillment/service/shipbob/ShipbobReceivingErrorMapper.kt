package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.fromJsonSafe
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.google.gson.Gson

private const val EXPECTED_ARRIVAL_DATE_FIELD = "ExpectedArrivalDate"
private const val PURCHASE_ORDER_NUMBER_FIELD = "PurchaseOrderNumber"
private const val INVALID_INVENTORY_IDS_MESSAGE = "Invalid Inventory IDs"
private const val WRONG_LOT_INFORMATION_MESSAGE = "Wrong Lot Information"
private const val PURCHASE_ORDER_ALREADY_EXISTS_MESSAGE = "PO reference already exists"

@TagProductArea(ProductArea.SHIPBOB)
internal object ShipbobReceivingErrorMapper {
    fun toRejectionCodes(body: String?, gson: Gson): List<FulfillmentInboundShipmentRejectionCode> {
        val messagesByField = body?.let { gson.fromJsonSafe<Map<String, List<String>>>(it) }.orEmpty()
        return messagesByField.entries
            .asSequence()
            .flatMap { (field, messages) -> messages.map { message -> toRejectionCode(field, message) } }
            .distinct()
            .toList()
            .ifEmpty { listOf(FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION) }
    }

    private fun toRejectionCode(field: String, message: String): FulfillmentInboundShipmentRejectionCode = when {
        field.endsWith(EXPECTED_ARRIVAL_DATE_FIELD) -> FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED
        message.contains(PURCHASE_ORDER_ALREADY_EXISTS_MESSAGE) -> FulfillmentInboundShipmentRejectionCode.REFERENCE_ALREADY_USED
        field.endsWith(PURCHASE_ORDER_NUMBER_FIELD) -> FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID
        message.contains(INVALID_INVENTORY_IDS_MESSAGE) -> FulfillmentInboundShipmentRejectionCode.PRODUCTS_NOT_SYNCED
        message.contains(WRONG_LOT_INFORMATION_MESSAGE) -> FulfillmentInboundShipmentRejectionCode.LOT_TRACKED_PRODUCT
        else -> FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION
    }
}
