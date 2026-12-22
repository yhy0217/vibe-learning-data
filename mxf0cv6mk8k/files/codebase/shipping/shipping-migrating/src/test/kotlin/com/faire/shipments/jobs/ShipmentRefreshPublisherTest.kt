package com.faire.shipments.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.event.Event
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRefreshPublisherTest {
    private val recordingEventPublisher = RecordingEventPublisher()

    private val publisher = ShipmentRefreshPublisher(
        eventPublisher = recordingEventPublisher,
    )

    private val tokenA: Token<SHIPMENT> = "shipmentA".toToken()
    private val tokenB: Token<SHIPMENT> = "shipmentB".toToken()

    @Test
    fun `immediate publish emits one event per token with delayHours = 0`() {
        publisher.publish(listOf(tokenA, tokenB))

        assertThat(recordingEventPublisher.publishedEvents).containsExactly(
            RefreshShipmentFromTrackingEvent(shipmentToken = tokenA, delayHours = 0),
            RefreshShipmentFromTrackingEvent(shipmentToken = tokenB, delayHours = 0),
        )
    }

    @Test
    fun `delayed publish emits one event per token with the requested delayHours`() {
        publisher.delayedPublish(listOf(tokenA, tokenB), delayHours = 3)

        assertThat(recordingEventPublisher.publishedEvents).containsExactly(
            RefreshShipmentFromTrackingEvent(shipmentToken = tokenA, delayHours = 3),
            RefreshShipmentFromTrackingEvent(shipmentToken = tokenB, delayHours = 3),
        )
    }

    @Test
    fun `empty list publishes nothing`() {
        publisher.publish(listOf())
        publisher.delayedPublish(listOf(), delayHours = 3)

        assertThat(recordingEventPublisher.publishedEvents).isEmpty()
    }

    private class RecordingEventPublisher : EventPublisher {
        val publishedEvents = mutableListOf<Event>()

        override fun <E : Event> publish(event: E) {
            publishedEvents.add(event)
        }

        override fun <E : Event> publishAsync(event: E) {
            error("not used by ShipmentRefreshPublisher")
        }

        override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime) {
            error("not used by ShipmentRefreshPublisher")
        }

        override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime) {
            error("not used by ShipmentRefreshPublisher")
        }
    }
}
