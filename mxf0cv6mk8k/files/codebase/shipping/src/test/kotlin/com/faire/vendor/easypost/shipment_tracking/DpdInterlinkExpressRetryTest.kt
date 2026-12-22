package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentCarrier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.SHIPPING)
internal class DpdInterlinkExpressRetryTest {
    @ParameterizedTest
    @EnumSource(value = ShipmentCarrier::class, names = ["DPD", "DPDUK"])
    fun `treats an Interlink Express tracker on a DPD shipment as the retry tracker`(shipmentProvider: ShipmentCarrier) {
        assertThat(
            DpdInterlinkExpressRetry.isRetryTrackerForDpdShipment(
                shipmentProvider = shipmentProvider,
                trackerCarrier = ShipmentCarrier.INTERLINK_EXPRESS,
            ),
        ).isTrue()
    }

    @ParameterizedTest
    @EnumSource(value = ShipmentCarrier::class, names = ["DPD", "DPDUK", "UPS"])
    fun `does not treat other tracker carriers on a DPD shipment as the retry tracker`(trackerCarrier: ShipmentCarrier) {
        assertThat(
            DpdInterlinkExpressRetry.isRetryTrackerForDpdShipment(
                shipmentProvider = ShipmentCarrier.DPD,
                trackerCarrier = trackerCarrier,
            ),
        ).isFalse()
    }

    @Test
    fun `does not treat an Interlink Express tracker on a non-DPD shipment as the retry tracker`() {
        assertThat(
            DpdInterlinkExpressRetry.isRetryTrackerForDpdShipment(
                shipmentProvider = ShipmentCarrier.ROYAL_MAIL,
                trackerCarrier = ShipmentCarrier.INTERLINK_EXPRESS,
            ),
        ).isFalse()
        assertThat(
            DpdInterlinkExpressRetry.isRetryTrackerForDpdShipment(
                shipmentProvider = null,
                trackerCarrier = ShipmentCarrier.INTERLINK_EXPRESS,
            ),
        ).isFalse()
    }
}
