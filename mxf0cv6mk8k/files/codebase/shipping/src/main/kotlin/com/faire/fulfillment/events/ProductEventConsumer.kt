package com.faire.fulfillment.events

import com.faire.catalogs.products.ProductEvent
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductEventConsumer @Inject constructor(
    private val fulfillmentProductUpdateService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ProductEvent> {
    override fun consumeBatch(events: List<ProductEvent>) {
        // TODO: Check if the fields Fulfillment cares about were changed and skip if not
        val distinctBrandTokens = events.mapToSet { it.brandToken }
        if (distinctBrandTokens.isEmpty()) return
        val fbfBrands = fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(
            brandTokens = fulfillmentProductUpdateService.filterFulfilledByFaireBrandsWithActiveIntegration(
                distinctBrandTokens,
            ),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (fbfBrands.isEmpty()) return

        // Filter out events that are not related to FBF brands and keep only the latest event per product
        val relevantEvents = events.asSequence()
            .filter { it.brandToken in fbfBrands }
            .groupBy { it.token.id }
            .map { (_, productEvents) -> productEvents.maxBy { it.createdAt } }

        logger.info("Processing ${relevantEvents.size} products with product events for ${fbfBrands.size} FBF brands")

        val jobs = relevantEvents.map { event ->
            FulfillmentCreateOrUpdateProductJob(
                brandToken = event.brandToken,
                productToken = event.token,
                productOptionDetails = listOf(),
            )
        }

        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
