package com.faire.shipping.fulfillment.service

data class FulfillmentUpdateInboundShipmentTrackingRequest(
    val carrierName: String,
    val containers: List<FulfillmentUpdateInboundShipmentContainerTracking>,
)

data class FulfillmentUpdateInboundShipmentContainerTracking(
    val containerNumber: Int,
    val trackingCode: String,
)
