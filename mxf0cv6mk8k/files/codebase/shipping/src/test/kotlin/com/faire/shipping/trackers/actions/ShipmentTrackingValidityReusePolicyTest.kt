package com.faire.shipping.trackers.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TRACKING_CODE = "123456789012"

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentTrackingValidityReusePolicyTest {
    @Test
    fun `reuses a settled result for the same tracking code and carrier`() {
        val settledResults = listOf(
            ShipmentTrackingValidity.VALID,
            ShipmentTrackingValidity.UNRECOGNIZED_CARRIER,
            ShipmentTrackingValidity.INVALID_TRACKING_CODE,
        )

        assertThat(settledResults).allSatisfy { savedResult ->
            assertThat(canReuse(savedResult = savedResult)).isTrue()
        }
    }

    @Test
    fun `does not reuse a result that may clear on a retry`() {
        assertThat(canReuse(savedResult = ShipmentTrackingValidity.TRANSIENT_ERROR)).isFalse()
        assertThat(canReuse(savedResult = ShipmentTrackingValidity.OTHER_ERROR)).isFalse()
    }

    @Test
    fun `does not reuse a result for a different tracking code`() {
        assertThat(canReuse(trackingCode = "999999999999")).isFalse()
    }

    @Test
    fun `does not reuse a result for a different carrier`() {
        assertThat(canReuse(carrier = ShipmentCarrier.UPS)).isFalse()
    }

    @Test
    fun `does not reuse a result when the request has no carrier we recognize`() {
        assertThat(
            canReuse(savedCarrier = ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN, carrier = null),
        ).isFalse()
    }

    private fun canReuse(
        savedCarrier: ShipmentTrackingCarrier = ShipmentTrackingCarrier.FEDEX,
        savedResult: ShipmentTrackingValidity = ShipmentTrackingValidity.VALID,
        trackingCode: String = TRACKING_CODE,
        carrier: ShipmentCarrier? = ShipmentCarrier.FEDEX,
    ): Boolean {
        return ShipmentTrackingValidityReusePolicy.canReuse(
            savedTrackingCode = TRACKING_CODE,
            savedCarrier = savedCarrier,
            savedResult = savedResult,
            trackingCode = trackingCode,
            carrier = carrier,
        )
    }
}
