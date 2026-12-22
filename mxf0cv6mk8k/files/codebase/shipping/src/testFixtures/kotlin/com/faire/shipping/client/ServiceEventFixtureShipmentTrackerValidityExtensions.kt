@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_TRACKING_VALIDATION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentTrackingValidityEvent

// Shipment-tracking-validity replication is keyed by the validity row token; the owning shipment is carried as shipmentToken.
private val SHIPMENT_TRACKING_VALIDITY_EVENTS by ServiceEventFixture.eventIdentifier<
    Token<SHIPMENT_TRACKING_VALIDATION>,
    ShipmentTrackingValidityEvent,
    >()

fun ServiceEventFixture.createShipmentTrackingValidity(
    shipmentToken: Token<SHIPMENT>,
    trackingCode: String,
    carrier: ShipmentTrackingCarrier,
    validationResult: ShipmentTrackingValidity,
    vendorErrorCode: String? = null,
    token: Token<SHIPMENT_TRACKING_VALIDATION> = tokenGenerator.generateToken(SHIPMENT_TRACKING_VALIDATION),
    version: Long = 1L,
): ShipmentTrackingValidityEvent = createEvent(SHIPMENT_TRACKING_VALIDITY_EVENTS, token) {
    ShipmentTrackingValidityEvent(
        token = token,
        version = version,
        shipmentToken = shipmentToken,
        trackingCode = trackingCode,
        carrier = carrier,
        validationResult = validationResult,
        vendorErrorCode = vendorErrorCode,
    )
}

fun ServiceEventFixture.singleShipmentTrackingValidityOrNull(token: Token<SHIPMENT_TRACKING_VALIDATION>): ShipmentTrackingValidityEvent? =
    getEventOrNull(SHIPMENT_TRACKING_VALIDITY_EVENTS, token)

fun ServiceEventFixture.getShipmentTrackingValidityEvents(): Collection<ShipmentTrackingValidityEvent> =
    getEvents(SHIPMENT_TRACKING_VALIDITY_EVENTS)

fun ServiceEventFixture.updateShipmentTrackingValidity(
    token: Token<SHIPMENT_TRACKING_VALIDATION>,
    eventModifier: (event: ShipmentTrackingValidityEvent) -> ShipmentTrackingValidityEvent,
): ShipmentTrackingValidityEvent = updateEvent(SHIPMENT_TRACKING_VALIDITY_EVENTS, token, eventModifier)
