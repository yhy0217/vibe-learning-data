package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentTrackingRequestBuilder {
    fun build(
        session: ReadSession,
        carrierName: String,
        dbContainers: Collection<DbFulfillmentInboundShipmentContainer>,
        requestedTrackingCodesByToken: Map<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>, String> = mapOf(),
    ): FulfillmentUpdateInboundShipmentTrackingRequest = FulfillmentUpdateInboundShipmentTrackingRequest(
        carrierName = carrierName,
        containers = dbContainers
            .sortedBy { it.containerNumber }
            .mapNotNull { dbContainer ->
                (requestedTrackingCodesByToken[dbContainer.token] ?: dbContainer.trackingCode)?.let { trackingCode ->
                    FulfillmentUpdateInboundShipmentContainerTracking(
                        containerNumber = dbContainer.containerNumber,
                        trackingCode = trackingCode,
                    )
                }
            },
    )
}
