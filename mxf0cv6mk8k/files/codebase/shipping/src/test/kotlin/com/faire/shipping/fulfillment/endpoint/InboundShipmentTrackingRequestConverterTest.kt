package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.UpdateInboundShipmentTrackingRequest
import com.faire.proto.shipping.UpdateInboundShipmentTrackingRequest.ContainerTracking
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val CARRIER = "Old Dominion"
private const val TRACKING_NUMBER = "1Z999AA10123456784"
private val CONTAINER_TOKEN = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
private val BLANK_CONTAINER_TOKEN = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()

private val REQUEST = UpdateInboundShipmentTrackingRequest(
    inboundShipmentToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT>().id,
    carrier = CARRIER,
    containers = listOf(ContainerTracking(containerToken = CONTAINER_TOKEN.id, trackingNumber = TRACKING_NUMBER)),
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentTrackingRequestConverterTest {
    @Test
    fun `toTrackingUpdate trims values and leaves out containers with a blank tracking number`() {
        val request = REQUEST.copy(
            carrier = " $CARRIER ",
            containers = listOf(
                ContainerTracking(containerToken = CONTAINER_TOKEN.id, trackingNumber = " $TRACKING_NUMBER "),
                ContainerTracking(containerToken = BLANK_CONTAINER_TOKEN.id, trackingNumber = " "),
            ),
        )

        assertThat(InboundShipmentTrackingRequestConverter.toTrackingUpdate(request)).isEqualTo(
            FulfillmentInboundShipmentTrackingUpdate(
                carrierName = CARRIER,
                containers = listOf(
                    FulfillmentInboundShipmentTrackingUpdate.Container(
                        inboundShipmentContainerToken = CONTAINER_TOKEN,
                        trackingCode = TRACKING_NUMBER,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `toTrackingUpdate rejects a blank carrier`() {
        assertThatThrownBy { InboundShipmentTrackingRequestConverter.toTrackingUpdate(REQUEST.copy(carrier = " ")) }
            .isBadRequest("carrier is required")
    }

    @Test
    fun `toTrackingUpdate rejects a request without any tracking number`() {
        val request = REQUEST.copy(
            containers = listOf(ContainerTracking(containerToken = CONTAINER_TOKEN.id, trackingNumber = " ")),
        )

        assertThatThrownBy { InboundShipmentTrackingRequestConverter.toTrackingUpdate(request) }
            .isBadRequest("At least one tracking number is required")
    }

    @Test
    fun `toTrackingUpdate rejects a container listed twice`() {
        val request = REQUEST.copy(containers = REQUEST.containers + REQUEST.containers)

        assertThatThrownBy { InboundShipmentTrackingRequestConverter.toTrackingUpdate(request) }
            .isBadRequest("Container ${CONTAINER_TOKEN.id} is listed more than once")
    }
}
