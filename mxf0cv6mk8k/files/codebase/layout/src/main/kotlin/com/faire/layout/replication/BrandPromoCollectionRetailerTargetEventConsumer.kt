package com.faire.layout.replication

import com.faire.brand.crm.BrandPromoCollectionRetailerTargetsEvent
import com.faire.brand.promos.LayoutBrandPromoCollectionFilteringServiceDataLoader
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandPromoCollectionRetailerTarget
import com.faire.layout.persistence.DbBrandPromoCollectionRetailerTarget.BrandPromoCollectionRetailerTargetId
import com.faire.layout.persistence.DbBrandPromoCollectionRetailerTargetTable
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 250

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCollectionRetailerTargetEventConsumer @Inject constructor(
    private val dataLoader: LayoutBrandPromoCollectionFilteringServiceDataLoader,
) :
    BatchReplicatedEntityEventConsumer<
        DbBrandPromoCollectionRetailerTarget,
        BrandPromoCollectionRetailerTargetsEvent,
        BrandPromoCollectionRetailerTargetId,
        >() {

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

    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbBrandPromoCollectionRetailerTarget>,
        events: Collection<BrandPromoCollectionRetailerTargetsEvent>,
    ) {
        events
            .mapToSet { it.retailerToken }
            .forEach(dataLoader::invalidateForRetailer)
    }
}
