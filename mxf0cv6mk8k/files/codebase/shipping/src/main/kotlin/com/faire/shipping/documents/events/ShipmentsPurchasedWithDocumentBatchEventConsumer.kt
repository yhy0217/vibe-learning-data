package com.faire.shipping.documents.events

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentsPurchasedWithDocumentBatchEvent
import com.faire.shipments.documents.ShipmentDocumentBatchUploadJobV2
import com.faire.shipments.documents.ShipmentDocumentService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
class ShipmentsPurchasedWithDocumentBatchEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ShipmentsPurchasedWithDocumentBatchEvent> {
    override fun consumeBatch(events: List<ShipmentsPurchasedWithDocumentBatchEvent>) {
        val jobs = events.map { event ->
            ShipmentDocumentBatchUploadJobV2(
                shipmentTokens = event.shipmentTokens,
                shipFromCountry = event.shipFromCountry,
                carrier = event.carrier,
                shipmentDocumentBatchToken = event.shipmentDocumentBatchToken,
                expectedShipDate = event.expectedShipDate,
                brandOrderToken = event.brandOrderToken,
                carrierUploadDelayMinutes = ShipmentDocumentService.carrierDocumentUploadDelayMinutes(event.carrier),
            )
        }

        jobPublisher.publishInBatch(jobs)
    }
}
