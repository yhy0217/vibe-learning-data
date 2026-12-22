package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobFulfillmentShipmentMapperTest {
    @Test
    fun `maps a fetched ShipBob shipment`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentPrice = FaireMoney(amountCents = 1234L, currency = "USD")
        val shipment = ShipbobGetOrderTestHelpers.createShipbobShipment(
            id = 777L,
            tracking = ShipbobGetOrderTestHelpers.createShipbobShipmentTracking(
                trackingNumber = "1ZTRACK",
                carrier = "UPS",
            ),
            products = listOf(
                ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(
                    referenceId = productOptionToken.id,
                    quantity = 3L,
                ),
            ),
        )

        val productIdentifiers = ShipbobFulfillmentShipmentMapper.toProductIdentifiers(shipment)

        assertThat(
            ShipbobFulfillmentShipmentMapper.toFulfillmentShipment(shipment, productIdentifiers, fulfillmentPrice),
        ).isEqualTo(
            ShippedFulfillmentShipment(
                externalShipmentId = "777",
                trackingNumber = "1ZTRACK",
                carrier = "UPS",
                fulfillmentPrice = fulfillmentPrice,
                shippedFulfillmentProductIdentifiers = listOf(
                    ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken, quantity = 3L),
                ),
            ),
        )
    }
}
