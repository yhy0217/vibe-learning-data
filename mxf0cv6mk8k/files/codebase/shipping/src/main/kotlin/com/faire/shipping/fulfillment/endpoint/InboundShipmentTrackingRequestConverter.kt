package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.UpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingUpdate

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object InboundShipmentTrackingRequestConverter {
    fun toTrackingUpdate(request: UpdateInboundShipmentTrackingRequest): FulfillmentInboundShipmentTrackingUpdate {
        val carrierName = requireRequestNotNull(request.carrier?.trimToNull()) { "carrier is required" }
        val containerTokens = request.containers.map { container ->
            requireRequestNotNull(container.containerToken) { "containerToken is required" }
                .toToken<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
        }
        val repeatedContainerTokens = containerTokens.groupBy { it }.filterValues { it.size > 1 }
        if (repeatedContainerTokens.isNotEmpty()) {
            throw ApiException.badRequest("Container ${repeatedContainerTokens.keys.first().id} is listed more than once")
        }
        val containers = request.containers.zip(containerTokens).mapNotNull { (container, containerToken) ->
            container.trackingNumber?.trimToNull()?.let { trackingCode ->
                FulfillmentInboundShipmentTrackingUpdate.Container(
                    inboundShipmentContainerToken = containerToken,
                    trackingCode = trackingCode,
                )
            }
        }
        if (containers.isEmpty()) {
            throw ApiException.badRequest("At least one tracking number is required")
        }
        return FulfillmentInboundShipmentTrackingUpdate(carrierName = carrierName, containers = containers)
    }
}
