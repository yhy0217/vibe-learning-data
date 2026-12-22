package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentTrackingIssue
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingTrackingErrorMapperTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "Tracking number for each box must be unique. Duplicate tracking number(s): 1Z999AA1 | DUPLICATE_TRACKING_NUMBER",
            "Tracking cannot be updated because ShipBob shipping labels were purchased for this order. | SHIPPING_LABELS_PURCHASED",
            "Tracking cannot be updated because shipping labels have already been generated for this order. | SHIPPING_LABELS_PURCHASED",
            "Invalid box number(s): 3 |",
        ],
    )
    fun `maps ShipBob's tracking error message to a tracking issue`(
        message: String,
        trackingIssue: FulfillmentInboundShipmentTrackingIssue?,
    ) {
        assertThat(ShipbobReceivingTrackingErrorMapper.toTrackingIssue("{\"\": [\"$message\"]}")).isEqualTo(trackingIssue)
    }
}
