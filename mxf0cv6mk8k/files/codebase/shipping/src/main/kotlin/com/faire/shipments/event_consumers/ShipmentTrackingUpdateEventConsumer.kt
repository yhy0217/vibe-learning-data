package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.jobs.update_shipments.ShipmentTrackingUpdateJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ShipmentTrackingUpdateEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ShipmentTrackingUpdateEvent> {
    override fun consumeBatch(events: List<ShipmentTrackingUpdateEvent>) {
        jobPublisher.publishInBatch(
            events.map { event -> ShipmentTrackingUpdateJob(event) },
        )
    }
}
