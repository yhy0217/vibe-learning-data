@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_INSURANCE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.shipments.ShipmentInsuranceEvent
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD

private val SHIPMENT_INSURANCE_EVENTS by ServiceEventFixture.eventIdentifier<Token<SHIPMENT_INSURANCE>, ShipmentInsuranceEvent>()

fun ServiceEventFixture.createShipmentInsurance(
    shipmentToken: Token<SHIPMENT>,
    token: Token<SHIPMENT_INSURANCE> = tokenGenerator.generateToken(SHIPMENT_INSURANCE),
    version: Long = 1L,
    status: ShipmentInsurance.Status = ShipmentInsurance.Status.ACTIVE,
    provider: ShipmentInsurance.Provider = ShipmentInsurance.Provider.EASY_POST,
    costMinor: Long = 100_00L,
    costCurrency: CurrencyUnit = USD,
): ShipmentInsuranceEvent = createEvent(SHIPMENT_INSURANCE_EVENTS, token) {
    ShipmentInsuranceEvent(
        token = token,
        version = version,
        shipmentToken = shipmentToken,
        status = status,
        provider = provider,
        costMinor = costMinor,
        costCurrency = costCurrency.code,
    )
}

fun ServiceEventFixture.singleShipmentInsuranceOrNull(
    token: Token<SHIPMENT_INSURANCE>,
): ShipmentInsuranceEvent? = getEventOrNull(SHIPMENT_INSURANCE_EVENTS, token)

fun ServiceEventFixture.updateShipmentInsurance(
    token: Token<SHIPMENT_INSURANCE>,
    eventModifier: (ShipmentInsuranceEvent) -> ShipmentInsuranceEvent,
): ShipmentInsuranceEvent = updateEvent(SHIPMENT_INSURANCE_EVENTS, token, eventModifier)
