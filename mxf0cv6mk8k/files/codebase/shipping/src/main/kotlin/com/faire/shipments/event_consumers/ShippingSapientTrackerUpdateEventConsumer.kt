package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShippingSapientTrackerUpdateEvent
import com.faire.vendor.sapient.jobs.SapientTrackerEventJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ShippingSapientTrackerUpdateEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ShippingSapientTrackerUpdateEvent> {
    override fun consumeBatch(events: List<ShippingSapientTrackerUpdateEvent>) {
        jobPublisher.publishInBatch(
            events.map { event -> SapientTrackerEventJob(event.sapientWebhookBody) },
        )
    }
}
