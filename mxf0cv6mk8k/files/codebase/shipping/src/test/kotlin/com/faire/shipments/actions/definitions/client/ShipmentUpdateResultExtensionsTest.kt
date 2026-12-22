package com.faire.shipments.actions.definitions.client

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ShipmentState
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.factory.ShipmentEntityWriter.ShipmentUpdateResult
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentUpdateResultExtensionsTest {
    private val gson = mockk<Gson> {
        every { toJson(any<Any>()) } answers { "json-${firstArg<ShipmentEvent>().token.id}" }
    }

    @Test
    fun `toUpdateShipmentsRpcResponse preserves order and copies event fields`() {
        val firstEvent = shipmentEvent()
        val secondEvent = shipmentEvent()

        val response = listOf(
            ShipmentUpdateResult(event = firstEvent, wroteNewMeasurements = true),
            ShipmentUpdateResult(event = secondEvent, wroteNewMeasurements = false),
        ).toUpdateShipmentsRpcResponse(gson)

        assertThat(response.shipmentEvents).hasSize(2)
        with(response.shipmentEvents[0]) {
            assertThat(token).isEqualTo(firstEvent.token.id)
            assertThat(version).isEqualTo(firstEvent.version)
            assertThat(state).isEqualTo(firstEvent.state)
            assertThat(eventJson).isEqualTo("json-${firstEvent.token.id}")
        }
        assertThat(response.shipmentEvents[1].token).isEqualTo(secondEvent.token.id)
        assertThat(response.shipmentEvents[1].eventJson).isEqualTo("json-${secondEvent.token.id}")
    }

    @Test
    fun `toUpdateShipmentsRpcResponse populates shipmentsWithNewMeasurements only when wroteNewMeasurements is true`() {
        val wrote = shipmentEvent()
        val didNotWrite = shipmentEvent()

        val response = listOf(
            ShipmentUpdateResult(event = wrote, wroteNewMeasurements = true),
            ShipmentUpdateResult(event = didNotWrite, wroteNewMeasurements = false),
        ).toUpdateShipmentsRpcResponse(gson)

        assertThat(response.shipmentsWithNewMeasurements).containsExactly(wrote.token.id)
    }

    @Test
    fun `toUpdateShipmentsRpcResponse on empty list returns empty fields`() {
        val response = listOf<ShipmentUpdateResult>().toUpdateShipmentsRpcResponse(gson)

        assertThat(response.shipmentEvents).isEmpty()
        assertThat(response.shipmentsWithNewMeasurements).isEmpty()
    }

    private fun shipmentEvent(): ShipmentEvent = ShipmentEvent(
        token = Token.generate(),
        version = 1L,
        state = ShipmentState.State.IN_TRANSIT,
        inTransitAt = null,
        deliveredAt = null,
    )
}
