package com.faire.product_based_collections

import com.faire.catalogs.products.ProductCreationEvent
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.sequences.chunked

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@Singleton
internal class DisplayProductIdProductCreationEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ProductCreationEvent> {
    override fun consumeBatch(events: List<ProductCreationEvent>) {
        val merchandisingProductEvents = events.filter { ev ->
            ev.source.createdWith == Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY
        }
        if (merchandisingProductEvents.isEmpty()) return

        val jobs = merchandisingProductEvents.asSequence()
            .map { it.token }
            .distinct()
            .chunked(10)
            .map { productTokens ->
                DisplayProductIdProductCreationJob(productTokens)
            }
            .toList()

        jobPublisher.publishInBatch(jobs)
    }
}
