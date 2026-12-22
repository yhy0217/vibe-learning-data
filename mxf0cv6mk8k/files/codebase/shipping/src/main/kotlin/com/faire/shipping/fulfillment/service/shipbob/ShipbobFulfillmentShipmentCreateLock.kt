package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST

internal object ShipbobFulfillmentShipmentCreateLock {
    fun lockName(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): String =
        "shipbob-fulfillment-shipment-create-${fulfillmentRequestToken.id}"
}
