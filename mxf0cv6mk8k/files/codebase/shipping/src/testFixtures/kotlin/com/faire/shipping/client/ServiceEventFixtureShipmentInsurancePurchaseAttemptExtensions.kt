@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_INSURANCE_PURCHASE_ATTEMPT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus.SUCCESS
import com.faire.shipments.ShipmentInsurancePurchaseAttemptEvent

private val SHIPMENT_INSURANCE_PURCHASE_ATTEMPT_EVENTS by
    ServiceEventFixture.eventIdentifier<Token<SHIPMENT_INSURANCE_PURCHASE_ATTEMPT>, ShipmentInsurancePurchaseAttemptEvent>()

fun ServiceEventFixture.createShipmentInsurancePurchaseAttempt(
    shipmentToken: Token<SHIPMENT>,
    token: Token<SHIPMENT_INSURANCE_PURCHASE_ATTEMPT> = tokenGenerator.generateToken(SHIPMENT_INSURANCE_PURCHASE_ATTEMPT),
    version: Long = 1L,
    status: ShipmentInsurancePurchaseAttemptStatus = SUCCESS,
    performCerReplication: Boolean = true,
): ShipmentInsurancePurchaseAttemptEvent =
    createEvent(SHIPMENT_INSURANCE_PURCHASE_ATTEMPT_EVENTS, token, performCerReplication) {
        ShipmentInsurancePurchaseAttemptEvent(
            token = token,
            version = version,
            shipmentToken = shipmentToken,
            status = status,
        )
    }

fun ServiceEventFixture.singleShipmentInsurancePurchaseAttemptOrNull(
    token: Token<SHIPMENT_INSURANCE_PURCHASE_ATTEMPT>,
): ShipmentInsurancePurchaseAttemptEvent? =
    getEventOrNull(SHIPMENT_INSURANCE_PURCHASE_ATTEMPT_EVENTS, token)

fun ServiceEventFixture.updateShipmentInsurancePurchaseAttempt(
    token: Token<SHIPMENT_INSURANCE_PURCHASE_ATTEMPT>,
    eventModifier: (event: ShipmentInsurancePurchaseAttemptEvent) -> ShipmentInsurancePurchaseAttemptEvent,
): ShipmentInsurancePurchaseAttemptEvent =
    updateEvent(SHIPMENT_INSURANCE_PURCHASE_ATTEMPT_EVENTS, token, eventModifier)
