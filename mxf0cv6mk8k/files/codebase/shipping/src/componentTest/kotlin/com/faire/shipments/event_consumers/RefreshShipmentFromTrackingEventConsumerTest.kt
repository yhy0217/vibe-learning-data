package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.NoopJobPublisher
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class RefreshShipmentFromTrackingEventConsumerTest {
    private val jobPublisher = NoopJobPublisher()
    private val clock = TestClock()
    private val consumer = RefreshShipmentFromTrackingEventConsumer(
        jobPublisher = jobPublisher,
        clock = clock,
    )

    @Test
    fun `consumer publishes a delayed UpdateOrderShipmentJob with the requested delay`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val delayHours = 5

        consumer.consumeBatch(
            listOf(
                RefreshShipmentFromTrackingEvent(
                    shipmentToken = shipmentToken,
                    delayHours = delayHours,
                ),
            ),
        )

        val delayedJobs = jobPublisher.getDelayedJobsByType<UpdateOrderShipmentJob>()
        assertThat(delayedJobs).hasSize(1)

        val delayedJob = delayedJobs.single()
        assertThat(delayedJob.job.shipmentTokens).containsExactly(shipmentToken)
        assertThat(delayedJob.publishAt).isEqualTo(clock.currentDateTime().plusHours(delayHours))
    }

    @Test
    fun `consumer publishes one delayed job per event in the batch`() {
        val firstShipmentToken = Token.generate<SHIPMENT>()
        val secondShipmentToken = Token.generate<SHIPMENT>()

        consumer.consumeBatch(
            listOf(
                RefreshShipmentFromTrackingEvent(shipmentToken = firstShipmentToken, delayHours = 1),
                RefreshShipmentFromTrackingEvent(shipmentToken = secondShipmentToken, delayHours = 7),
            ),
        )

        val delayedJobs = jobPublisher.getDelayedJobsByType<UpdateOrderShipmentJob>()
        assertThat(delayedJobs).hasSize(2)

        assertThat(delayedJobs[0].job.shipmentTokens).containsExactly(firstShipmentToken)
        assertThat(delayedJobs[0].publishAt).isEqualTo(clock.currentDateTime().plusHours(1))

        assertThat(delayedJobs[1].job.shipmentTokens).containsExactly(secondShipmentToken)
        assertThat(delayedJobs[1].publishAt).isEqualTo(clock.currentDateTime().plusHours(7))
    }

    @Test
    fun `consumer does nothing when given an empty batch`() {
        consumer.consumeBatch(listOf())

        assertThat(jobPublisher.getDelayedJobsByType<UpdateOrderShipmentJob>()).isEmpty()
    }
}
