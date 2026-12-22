package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.FetchShipmentDataEvent
import com.faire.shipments.jobs.update_shipments.FetchShipmentDataJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
class FetchShipmentDataEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<FetchShipmentDataEvent> {
    override fun consumeBatch(events: List<FetchShipmentDataEvent>) {
        jobPublisher.publishInBatch(
            events.map { event -> FetchShipmentDataJob(event.shipmentTokens) },
        )
    }
}
