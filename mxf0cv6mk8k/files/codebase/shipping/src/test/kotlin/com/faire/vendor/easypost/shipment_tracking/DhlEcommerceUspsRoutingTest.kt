package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentCarrier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SHIPPING)
internal class DhlEcommerceUspsRoutingTest {
    @ParameterizedTest
    @ValueSource(strings = ["9212345678901234567891", "420954489312345678901234567890", "9412345678901234567899"])
    fun `routes valid standalone and ZIP-prefixed barcodes through USPS`(trackingCode: String) {
        assertThat(DhlEcommerceUspsRouting.usesUsps(ShipmentCarrier.DHL_ECOMMERCE, trackingCode)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "00340434123456789012",
            "RR123456789DE",
            "9212345678901234567892",
            "420954489312345678901234567891",
            "421954489312345678901234567890",
            "42095448931234567890123456789",
            "9512345678901234567898",
            "9212345678901234567891 ",
        ],
    )
    fun `does not reroute other DHL formats or malformed barcodes`(trackingCode: String) {
        assertThat(DhlEcommerceUspsRouting.usesUsps(ShipmentCarrier.DHL_ECOMMERCE, trackingCode)).isFalse()
    }

    @Test
    fun `does not reroute another carrier`() {
        assertThat(DhlEcommerceUspsRouting.usesUsps(ShipmentCarrier.DHL_EXPRESS, "9212345678901234567891")).isFalse()
    }
}
