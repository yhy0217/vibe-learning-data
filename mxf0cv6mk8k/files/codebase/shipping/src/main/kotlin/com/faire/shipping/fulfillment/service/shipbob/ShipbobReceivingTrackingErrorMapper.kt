package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingIssue

private const val DUPLICATE_TRACKING_NUMBER_MESSAGE = "Tracking number for each box must be unique"
private val SHIPPING_LABELS_EXIST_MESSAGES = listOf(
    "ShipBob shipping labels were purchased",
    "shipping labels have already been generated",
)

@TagProductArea(ProductArea.SHIPBOB)
internal object ShipbobReceivingTrackingErrorMapper {
    fun toTrackingIssue(body: String?): FulfillmentInboundShipmentTrackingIssue? = when {
        body == null -> null
        body.contains(DUPLICATE_TRACKING_NUMBER_MESSAGE) -> FulfillmentInboundShipmentTrackingIssue.DUPLICATE_TRACKING_NUMBER
        SHIPPING_LABELS_EXIST_MESSAGES.any { body.contains(it) } -> FulfillmentInboundShipmentTrackingIssue.SHIPPING_LABELS_PURCHASED
        else -> null
    }
}
