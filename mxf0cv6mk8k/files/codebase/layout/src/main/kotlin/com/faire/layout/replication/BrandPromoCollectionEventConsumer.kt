package com.faire.layout.replication

import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brand.promos.BrandPromoCollectionEventRehydrator
import com.faire.brand.promos.LayoutActiveBrandPromoCollectionTokensCache
import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandPromoCollectionEventConsumer @Inject constructor(
    private val productBrandPromoCollectionLookupTable: ProductBrandPromoCollectionLookupTable,
    private val activeTokensCache: LayoutActiveBrandPromoCollectionTokensCache,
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
        activeTokensCache.invalidateBrands(rehydratedEvents.values.map { it.brandToken })
    }
}
