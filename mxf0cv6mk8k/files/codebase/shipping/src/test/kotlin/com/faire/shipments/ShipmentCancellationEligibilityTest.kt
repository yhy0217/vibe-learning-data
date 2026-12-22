package com.faire.shipments

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentState
import com.faire.proto.data.ShipmentState.State.DELIVERED
import com.faire.proto.data.ShipmentState.State.IN_TRANSIT
import com.faire.proto.data.ShipmentState.State.NEW
import com.faire.proto.data.ShipmentState.State.RETURNED
import com.faire.proto.data.ShipmentState.State.SHIPMENT_COSTS_FINALIZED
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentCancellationEligibilityTest {
    @Test
    fun `states before in-transit can always be cancelled`() {
        assertThat(shipment(NEW).canBeCancelled(allowShipmentsThatNeverShipped = false)).isTrue()
        assertThat(shipment(NEW).canBeCancelled(allowShipmentsThatNeverShipped = true)).isTrue()
    }

    @Test
    fun `states from in-transit onwards cannot be cancelled by default`() {
        for (state in listOf(IN_TRANSIT, SHIPMENT_COSTS_FINALIZED, DELIVERED, RETURNED)) {
            assertThat(shipment(state).canBeCancelled(allowShipmentsThatNeverShipped = false)).isFalse()
        }
    }

    @Test
    fun `opting in cancels states past in-transit only when the carrier never scanned the label`() {
        assertThat(shipment(IN_TRANSIT).canBeCancelled(allowShipmentsThatNeverShipped = true)).isTrue()
        assertThat(shipment(SHIPMENT_COSTS_FINALIZED).canBeCancelled(allowShipmentsThatNeverShipped = true)).isTrue()

        val scannedAt = DateTime.parse("2026-08-12T00:00:00Z")
        assertThat(shipment(IN_TRANSIT, inTransitAt = scannedAt).canBeCancelled(allowShipmentsThatNeverShipped = true))
            .isFalse()
        assertThat(
            shipment(SHIPMENT_COSTS_FINALIZED, inTransitAt = scannedAt)
                .canBeCancelled(allowShipmentsThatNeverShipped = true),
        ).isFalse()
    }

    @Test
    fun `opting in never cancels a delivered or returned shipment`() {
        assertThat(shipment(DELIVERED).canBeCancelled(allowShipmentsThatNeverShipped = true)).isFalse()
        assertThat(shipment(RETURNED).canBeCancelled(allowShipmentsThatNeverShipped = true)).isFalse()
    }

    private fun shipment(
        state: ShipmentState.State,
        inTransitAt: DateTime? = null,
    ): ShipmentEvent = ShipmentEvent(
        token = "s_test".toToken<SHIPMENT>(),
        version = 1L,
        state = state,
        inTransitAt = inTransitAt,
    )
}
