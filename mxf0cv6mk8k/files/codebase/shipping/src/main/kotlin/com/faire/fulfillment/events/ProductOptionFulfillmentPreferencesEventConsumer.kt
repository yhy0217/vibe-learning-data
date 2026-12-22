package com.faire.fulfillment.events

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.ProductOptionFulfillmentPreferences
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Listens to [ProductOptionFulfillmentPreferencesEvent] and triggers async work to send the
 * fulfillment preferences to ShipBob.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionFulfillmentPreferencesEventConsumer @Inject constructor(
    private val fulfillmentProductService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ProductOptionFulfillmentPreferencesEvent> {
    override fun consumeBatch(events: List<ProductOptionFulfillmentPreferencesEvent>) {
        val distinctBrandTokens = events.mapToSet { it.brandToken }
        if (distinctBrandTokens.isEmpty()) return

        val fbfBrands = fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(
            brandTokens = fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(distinctBrandTokens),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (fbfBrands.isEmpty()) return

        // Dedup so we keep only the latest event per option, and bucket by product so each job
        // covers exactly one product.
        val latestEventPerOption = events.asSequence()
            .filter { it.brandToken in fbfBrands }
            .groupBy { it.productOptionToken }
            .values
            .map { eventsForOption -> eventsForOption.maxBy { it.version } }
            .toList()
        if (latestEventPerOption.isEmpty()) return

        val jobs = latestEventPerOption.groupBy { it.productToken }.map { (productToken, productEvents) ->
            val brandToken = productEvents.first().brandToken
            FulfillmentCreateOrUpdateProductJob(
                brandToken = brandToken,
                productToken = productToken,
                productOptionDetails = listOf(),
                fulfillmentPreferences = productEvents.map { event ->
                    ProductOptionFulfillmentPreferences(
                        productOptionToken = event.productOptionToken,
                        fulfillmentBarcodes = event.fulfillmentBarcodes,
                    )
                },
            )
        }

        jobPublisher.publishInBatch(jobs)
    }
}
