package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.jobs.update_shipments.ShipmentTrackingUpdateJob
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentTrackingUpdateEventConsumerTest {
    private val jobPublisher = mockk<JobPublisher>()

    private val publishedBatches = mutableListOf<List<MqJob>>()

    private val consumer = ShipmentTrackingUpdateEventConsumer(
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        every { jobPublisher.publishInBatch(any<List<MqJob>>()) } answers {
            publishedBatches.add(firstArg())
        }
    }

    @Test
    fun `publishes a job per event`() {
        val events = listOf(eventForShipment(), eventForShipment())

        consumer.consumeBatch(events)

        assertThat(publishedJobs().map { it.event.shipmentToken })
            .containsExactlyElementsOf(events.map { it.shipmentToken })
    }

    private fun eventForShipment(): ShipmentTrackingUpdateEvent {
        return ShipmentTrackingUpdateEvent(
            shipmentToken = Token.generate<SHIPMENT>(),
            shipmentTrackingVendor = ShipmentTrackingVendor.EASY_POST,
        )
    }

    private fun publishedJobs(): List<ShipmentTrackingUpdateJob> {
        return publishedBatches.flatten().filterIsInstance<ShipmentTrackingUpdateJob>()
    }
}
