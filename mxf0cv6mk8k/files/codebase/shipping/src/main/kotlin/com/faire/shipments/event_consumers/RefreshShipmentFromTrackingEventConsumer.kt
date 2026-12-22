package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RefreshShipmentFromTrackingEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
) : BatchEventConsumer<RefreshShipmentFromTrackingEvent> {
    override fun consumeBatch(events: List<RefreshShipmentFromTrackingEvent>) {
        val now = clock.currentDateTime()
        for (event in events) {
            val job = UpdateOrderShipmentJob(shipmentTokens = listOf(event.shipmentToken))
            jobPublisher.delayedPublish(job, now.plusHours(event.delayHours))
        }
    }
}
