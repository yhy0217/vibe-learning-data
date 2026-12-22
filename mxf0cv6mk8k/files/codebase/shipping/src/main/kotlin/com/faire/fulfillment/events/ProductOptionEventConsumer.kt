package com.faire.fulfillment.events

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.jobs.ProductOptionDetails
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionEventConsumer @Inject constructor(
    private val fulfillmentProductUpdateService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<ProductOptionEvent> {
    override fun consumeBatch(events: List<ProductOptionEvent>) {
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

        // Dedup before partitioning so that at most one event per option flows into either branch.
        // Otherwise a batch containing both an active and a SOFT_DELETED event for the same option
        // would fan out into both branches and produce conflicting jobs.
        val latestEventPerOption = events.asSequence()
            .filter { it.brandToken in fbfBrands }
            .groupBy { it.token }
            .values
            .map { eventsForOption -> eventsForOption.maxBy { it.version } }

        val (softDeletedEvents, activeEvents) = latestEventPerOption
            .partition { it.lifecycleState == Product.LifecycleState.SOFT_DELETED }

        publishDeactivateJobs(softDeletedEvents)
        publishCreateOrUpdateJobs(activeEvents, fbfBrands)
    }

    private fun publishDeactivateJobs(softDeletedEvents: List<ProductOptionEvent>) {
        jobPublisher.publishInBatch(
            softDeletedEvents.map { event ->
                FulfillmentDeactivateVendorVariantJob(
                    brandToken = event.brandToken,
                    productToken = event.productToken,
                    productOptionToken = event.token,
                    optionName = event.name,
                    brandCode = event.brandCode,
                )
            },
        )
    }

    private fun publishCreateOrUpdateJobs(
        activeEvents: List<ProductOptionEvent>,
        fbfBrands: Set<Token<BRAND>>,
    ) {
        val eventsByProduct = activeEvents.groupBy { it.productToken }
        if (eventsByProduct.isEmpty()) return

        logger.info("Processing ${eventsByProduct.size} products with option events for ${fbfBrands.size} FBF brands")

        jobPublisher.publishInBatch(
            eventsByProduct.map { (productToken, productEvents) ->
                val brandToken = productEvents.first().brandToken // All events for this product share the same `brandToken`
                val productOptionDetails = productEvents.map { event ->
                    ProductOptionDetails(
                        productOptionToken = event.token,
                        optionName = event.name,
                        hasTesters = event.hasTesters ?: false,
                        brandCode = event.brandCode,
                        gtin = event.globalTradeItemNumber?.code,
                        tariffCode = event.tariffCode,
                        wholesalePriceCents = event.prices
                            .firstOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
                            ?.wholesalePrice?.amountCents,
                    )
                }
                FulfillmentCreateOrUpdateProductJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionDetails = productOptionDetails,
                )
            },
        )
    }
}
