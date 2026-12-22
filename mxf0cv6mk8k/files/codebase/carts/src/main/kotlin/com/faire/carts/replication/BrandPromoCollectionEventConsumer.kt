package com.faire.carts.replication

import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brand.promos.BrandPromoCollectionEventRehydrator
import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203
import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.carts.brand_cart_details.IdentifyBrandsForBrandCartDetailsRecomputeJob
import com.faire.carts.brand_cart_details.IdentifyProductsForBrandCartDetailsRecomputeJob
import com.faire.carts.persistence.DbBrandPromoCollection
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPromoCollection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandPromoCollectionEventConsumer @Inject constructor(
    private val productBrandPromoCollectionLookupTable: ProductBrandPromoCollectionLookupTable,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : BatchReplicatedExposedEntityEventConsumer<
    DbBrandPromoCollection,
    BrandPromoCollectionEvent,
    BRAND_PROMO_COLLECTION,
    >() {
    override fun updateEntities(events: Map<Token<BRAND_PROMO_COLLECTION>, BrandPromoCollectionEvent>) {
        val rehydratedEvents = events.mapValues { BrandPromoCollectionEventRehydrator.rehydrate(it.value) }
        super.updateEntities(rehydratedEvents)

        for (event in rehydratedEvents.values) {
            productBrandPromoCollectionLookupTable.invalidateBrand(event.brandToken)
        }

        publishBrandCartDetailsRecomputeJobs(rehydratedEvents.values)
    }

    private fun publishBrandCartDetailsRecomputeJobs(events: Collection<BrandPromoCollectionEvent>) {
        if (!settings.get(LoggingMdc.rootOperationIdOrNew(), ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203)) return

        val maxEntitiesPerJob = settings.get(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB)

        val (productPromos, brandPromos) = events.partition { it.type == BrandPromoCollection.Type.PRODUCT }

        val brandRecomputeJobs = brandPromos.asSequence()
            // map + distinct instead of mapToSet to avoid creating an intermediate collection
            .map { it.brandToken }
            .distinct()
            .chunked(maxEntitiesPerJob) { IdentifyBrandsForBrandCartDetailsRecomputeJob(entityTokens = it.toSet()) }

        val productRecomputeJobs = productPromos.asSequence()
            // flatMap + distinct instead of flatMapToSet to avoid creating an intermediate collection
            .flatMap { it.brandPromos.mapNotNull { brandPromo -> brandPromo.productToken } }
            .distinct()
            .chunked(maxEntitiesPerJob) { IdentifyProductsForBrandCartDetailsRecomputeJob(entityTokens = it.toSet()) }

        // Chunk again so we publish at most 100 jobs per batch, since the above chunking could create potentially many jobs.
        (brandRecomputeJobs + productRecomputeJobs).toList().chunked(100, jobPublisher::publishInBatch)
    }
}
