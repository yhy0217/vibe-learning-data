package com.faire.carts.replication

import com.faire.brand.crm.BrandPromoCollectionRetailerTargetsEvent
import com.faire.brand.promos.CartsBrandPromoCollectionFilteringServiceDataLoader
import com.faire.carts.persistence.DbBrandPromoCollectionRetailerTarget
import com.faire.carts.persistence.DbBrandPromoCollectionRetailerTarget.BrandPromoCollectionRetailerTargetId
import com.faire.carts.persistence.DbBrandPromoCollectionRetailerTargetTable
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 250

private val logger = Logger.getLogger(ProductArea.BRAND_PROMOS)

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCollectionRetailerTargetEventConsumer @Inject constructor(
    private val dataLoader: CartsBrandPromoCollectionFilteringServiceDataLoader,
) :
    BatchReplicatedEntityEventConsumer<
        DbBrandPromoCollectionRetailerTarget,
        BrandPromoCollectionRetailerTargetsEvent,
        BrandPromoCollectionRetailerTargetId,
        >() {

    override fun afterCommit(events: List<BrandPromoCollectionRetailerTargetsEvent>) {
        events.mapToSet { it.retailerToken }
            .forEach { retailerToken ->
                try {
                    dataLoader.invalidateForRetailer(retailerToken)
                } catch (exception: Exception) {
                    logger.warn(
                        throwable = exception,
                        message = "Failed to invalidate targeted brand promo collection cache entry after replication.",
                        metadata = mapOf("retailer_token" to retailerToken.id),
                    )
                }
            }
    }

    override fun toEntityKey(
        event: BrandPromoCollectionRetailerTargetsEvent,
    ): BrandPromoCollectionRetailerTargetId =
        BrandPromoCollectionRetailerTargetId(
            brandPromoCollectionToken = event.brandPromoCollectionToken,
            retailerToken = event.retailerToken,
        )

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandPromoCollectionRetailerTargetId>,
    ): Map<BrandPromoCollectionRetailerTargetId, DbBrandPromoCollectionRetailerTarget> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { target ->
                    addIn(target.cid, chunk)
                }.list()
            }
            .associateBy { it.cid }
    }
}
