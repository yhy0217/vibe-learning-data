package com.faire.shipping.fulfillment.jobs

/**
 * Enum representing all supported ShipBob webhook topics.
 */
internal enum class ShipbobWebhookTopic(val value: String) {
    SHIPPED("order.shipped"),
    SHIPMENT_DELIVERED("order.shipment.delivered"),
    SHIPMENT_CANCELED("order.shipment.cancelled"),
    SHIPMENT_EXCEPTION("order.shipment.exception"),
    SHIPMENT_ON_HOLD("order.shipment.on_hold"),
    ;

    companion object {
        fun fromString(value: String): ShipbobWebhookTopic? {
            return entries.firstOrNull { it.value == value }
        }
    }
}

/**
 * Base interface for all ShipBob webhook events.
 */
internal interface ShipbobWebhookEvent

/**
 * Event payload for the "order.shipped" webhook topic.
 * This event is triggered when an order has been shipped by ShipBob.
 */
internal data class ShipbobShippedEvent(
    val payload: ShipbobOrderShippedPayload,
) : ShipbobWebhookEvent

/**
 * Event payload for the "order.shipment.delivered" webhook topic.
 * This event is triggered when a shipment has been delivered.
 */
internal data class ShipbobShipmentDeliveredEvent(
    val payload: ShipbobShipmentPayload,
) : ShipbobWebhookEvent

/**
 * Event payload for the "order.shipment.canceled" webhook topic.
 * This event is triggered when a shipment has been canceled.
 */
internal data class ShipbobShipmentCanceledEvent(
    val payload: ShipbobShipmentPayload,
) : ShipbobWebhookEvent

/**
 * Event payload for the "order.shipment.exception" webhook topic.
 * This event is triggered when a shipment encounters an exception.
 */
internal data class ShipbobShipmentExceptionEvent(
    val payload: ShipbobShipmentPayload,
) : ShipbobWebhookEvent

/**
 * Event payload for the "order.shipment.on_hold" webhook topic.
 * This event is triggered when a shipment is placed on hold.
 */
internal data class ShipbobShipmentOnHoldEvent(
    val payload: ShipbobShipmentPayload,
) : ShipbobWebhookEvent
