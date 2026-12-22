package com.faire.fulfillment.events

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)
private val REQUIRED_SYNC_CONFIGS: Set<FulfillmentConfigType> = setOf(
    FulfillmentConfigType.PRODUCT_SYNC,
    FulfillmentConfigType.PREPACK_SYNC,
)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductCollectionEventConsumer @Inject constructor(
    private val fulfillmentProductService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ProductCollectionEvent> {
    override fun consumeBatch(events: List<ProductCollectionEvent>) {
        val distinctBrandTokens = events.mapToSet { it.brandToken }
        if (distinctBrandTokens.isEmpty()) return

        val activeFbfBrands = fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(
            distinctBrandTokens,
        )
        if (activeFbfBrands.isEmpty()) return

        val eligibleBrands = fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(
            brandTokens = activeFbfBrands,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypes = REQUIRED_SYNC_CONFIGS,
        )
        if (eligibleBrands.isEmpty()) return

        val latestEventPerCollection = events.asSequence()
            .filter { it.brandToken in eligibleBrands }
            .groupBy { it.token }
            .values
            .map { eventsForCollection -> eventsForCollection.maxBy { it.version } }

        val jobs = latestEventPerCollection
            .flatMap { event ->
                event.extractProductTokens().map { productToken ->
                    FulfillmentSyncProductPrepacksJob(
                        brandToken = event.brandToken,
                        productToken = productToken,
                    )
                }
            }
            .distinct()

        if (jobs.isEmpty()) return

        logger.info("Processing ${jobs.size} products with product collection events for ${eligibleBrands.size} FBF brands")
        jobPublisher.publishInBatch(jobs)
    }

    private fun ProductCollectionEvent.extractProductTokens(): Set<Token<PRODUCT>> = buildSet {
        for (item in prepackItems) {
            add(item.productToken)
        }
        for (item in inactivePrepackItems) {
            add(item.productToken)
        }
    }
}
