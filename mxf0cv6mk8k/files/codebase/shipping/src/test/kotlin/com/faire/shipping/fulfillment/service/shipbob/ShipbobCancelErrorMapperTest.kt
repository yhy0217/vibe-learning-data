package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentCancelIssue
import com.faire.vendor.shipbob.ShipbobGson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobCancelErrorMapperTest {
    private val gson = ShipbobGson.create()

    @Test
    fun `maps each documented cancel error to its cancel issue`() {
        val expectedIssuesByMessage = mapOf(
            "Shipping labels already generated." to FulfillmentInboundShipmentCancelIssue.SHIPPING_LABELS_PURCHASED,
            "This WRO cannot be canceled because it is linked to one or more UROs. Please unlink the UROs before " +
                "canceling the WRO." to FulfillmentInboundShipmentCancelIssue.LINKED_TO_RECEIVING_ORDER,
            "The receiving process has already been initiated for this order." to
                FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE,
            "One or more boxes associated with this order have already begun processing." to
                FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE,
            "This WRO cannot be canceled because it was created by a site move." to
                FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT,
            "This WRO cannot be canceled because it is the result of an internal inventory transfer. Contact " +
                "support@shipbob.com for more details." to FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT,
            "Unable to cancel the receiving order. Please try again or contact support." to
                FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT,
        )

        assertThat(expectedIssuesByMessage.mapValues { (message, _) -> toCancelIssue(message) })
            .isEqualTo(expectedIssuesByMessage)
    }

    @Test
    fun `an unrecognized message or body has no cancel issue`() {
        assertThat(toCancelIssue("Something new went wrong")).isNull()
        assertThat(ShipbobCancelErrorMapper.toCancelIssue("not json", gson)).isNull()
        assertThat(ShipbobCancelErrorMapper.toCancelIssue(null, gson)).isNull()
    }

    private fun toCancelIssue(message: String): FulfillmentInboundShipmentCancelIssue? =
        ShipbobCancelErrorMapper.toCancelIssue(gson.toJson(mapOf("" to listOf(message))), gson)
}
