package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.vendor.shipbob.ShipbobGson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingErrorMapperTest {
    private val gson = ShipbobGson.create()

    @Test
    fun `field errors for the arrival date and the PO both come back from one response`() {
        val body = """
            {
              "ReceivingOrderToCreate.ExpectedArrivalDate": ["Expected arrival date must be in the future"],
              "ReceivingOrderToCreate.PurchaseOrderNumber": ["Purchase Order Number contains invalid characters"]
            }
        """.trimIndent()

        assertThat(ShipbobReceivingErrorMapper.toRejectionCodes(body, gson)).containsExactly(
            FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
            FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID,
        )
    }

    @Test
    fun `general errors under the empty key map by message`() {
        val body = """
            {
              "": [
                "Invalid Inventory IDs: 999999998,999999999",
                "Wrong Lot Information Provided For Inventory IDs: 10026739",
                "PO reference already exists",
                "Invalid Fulfillment Center"
              ]
            }
        """.trimIndent()

        assertThat(ShipbobReceivingErrorMapper.toRejectionCodes(body, gson)).containsExactly(
            FulfillmentInboundShipmentRejectionCode.PRODUCTS_NOT_SYNCED,
            FulfillmentInboundShipmentRejectionCode.LOT_TRACKED_PRODUCT,
            FulfillmentInboundShipmentRejectionCode.REFERENCE_ALREADY_USED,
            FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION,
        )
    }

    @Test
    fun `a body that is not a field to messages map is an unrecognized rejection`() {
        assertThat(ShipbobReceivingErrorMapper.toRejectionCodes("Unexpected character", gson))
            .containsExactly(FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION)
    }
}
