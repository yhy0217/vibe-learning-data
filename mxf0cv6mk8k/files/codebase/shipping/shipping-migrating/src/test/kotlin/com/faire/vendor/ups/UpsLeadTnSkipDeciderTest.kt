package com.faire.vendor.ups

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.ups.UpsLeadTnSkipDecider.Decision
import com.faire.vendor.ups.UpsLeadTnSkipDecider.ShipmentSnapshot
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnSkipDeciderTest {
    private val now: DateTime = DateTime(2024, 1, 15, 10, 0)

    @Test
    fun `empty input returns NoMatchingShipment`() {
        assertThat(UpsLeadTnSkipDecider.decide(listOf()))
            .isEqualTo(Decision.NoMatchingShipment)
    }

    @Test
    fun `single matching shipment with trackingCodeHasAssociatedShipments=false returns Skip`() {
        assertThat(
            UpsLeadTnSkipDecider.decide(
                listOf(ShipmentSnapshot(trackingCodeHasAssociatedShipments = false, recencyKey = now)),
            ),
        ).isEqualTo(Decision.Skip)
    }

    @Test
    fun `single matching shipment with trackingCodeHasAssociatedShipments=true returns Upload`() {
        assertThat(
            UpsLeadTnSkipDecider.decide(
                listOf(ShipmentSnapshot(trackingCodeHasAssociatedShipments = true, recencyKey = now)),
            ),
        ).isEqualTo(Decision.Upload)
    }

    @Test
    fun `single matching shipment with trackingCodeHasAssociatedShipments=null returns Upload`() {
        assertThat(
            UpsLeadTnSkipDecider.decide(
                listOf(ShipmentSnapshot(trackingCodeHasAssociatedShipments = null, recencyKey = now)),
            ),
        ).isEqualTo(Decision.Upload)
    }

    @Test
    fun `when carrier recycled the tracking code, the most recent match wins (older false, newer null)`() {
        // The realistic recycling scenario the partition rule has to defend against: an old
        // shipment that's known to be single-parcel paired with a brand-new shipment we
        // haven't determined yet. Expect Upload — the new shipment deserves its UPS lookup.
        val stale = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = false,
            recencyKey = now.minusMonths(5),
        )
        val current = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = null,
            recencyKey = now.minusDays(1),
        )
        assertThat(UpsLeadTnSkipDecider.decide(listOf(stale, current))).isEqualTo(Decision.Upload)
    }

    @Test
    fun `when carrier recycled the tracking code, the most recent match wins (older null, newer false)`() {
        // Inverse of the above: the new shipment is the one we've confirmed is single-parcel.
        // Expect Skip even though an older match looks ambiguous.
        val stale = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = null,
            recencyKey = now.minusMonths(5),
        )
        val current = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = false,
            recencyKey = now.minusDays(1),
        )
        assertThat(UpsLeadTnSkipDecider.decide(listOf(stale, current))).isEqualTo(Decision.Skip)
    }

    @Test
    fun `every matching shipment false returns Skip regardless of count`() {
        val a = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = false,
            recencyKey = now.minusMonths(5),
        )
        val b = ShipmentSnapshot(
            trackingCodeHasAssociatedShipments = false,
            recencyKey = now.minusDays(1),
        )
        assertThat(UpsLeadTnSkipDecider.decide(listOf(a, b))).isEqualTo(Decision.Skip)
    }
}
