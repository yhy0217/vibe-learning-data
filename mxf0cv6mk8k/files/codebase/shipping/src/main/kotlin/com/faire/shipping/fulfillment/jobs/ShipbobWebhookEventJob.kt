package com.faire.shipping.fulfillment.jobs

import com.faire.core.jobqueue.MqJob

internal data class ShipbobShipmentCost(
    val amount: Double,
    val currencyCode: String,
    val surcharges: List<ShipbobShipmentSurcharge>,
    val residentialSurchargeMissing: Boolean = false,
)

internal data class ShipbobShipmentSurcharge(
    val amount: Double,
    val currencyCode: String?,
)

internal data class ShipbobOrderShippedEventJob(
    val event: ShipbobShippedEvent,
    val shipmentCosts: Map<Int, ShipbobShipmentCost>? = null,
) : MqJob

/**
 * Job to handle ShipBob shipment.* webhook events.
 * Contains the topic and fully parsed payload, shared across all shipment events
 * (delivered, canceled, exception, on_hold).
 */
internal data class ShipbobShipmentEventJob(
    val topic: ShipbobWebhookTopic,
    val payload: ShipbobShipmentPayload,
) : MqJob
