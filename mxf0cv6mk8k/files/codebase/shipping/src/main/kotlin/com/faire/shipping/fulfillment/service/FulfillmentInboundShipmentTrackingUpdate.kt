package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER

internal data class FulfillmentInboundShipmentTrackingUpdate(
    val carrierName: String,
    val containers: List<Container>,
) {
    data class Container(
        val inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val trackingCode: String,
    )
}
