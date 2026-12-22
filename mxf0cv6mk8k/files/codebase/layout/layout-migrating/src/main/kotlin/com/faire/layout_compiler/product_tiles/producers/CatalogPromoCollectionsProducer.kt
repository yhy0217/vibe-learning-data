package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.CATALOG_PROMO_COLLECTION_PRODUCER_BATCH_SIZE
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer fetches CatalogPromoCollections.
 */
@Singleton
class CatalogPromoCollectionsProducer @Inject internal constructor(
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
) : Producer {
    @Produces
    fun produces(
        @Batched(CATALOG_PROMO_COLLECTION_PRODUCER_BATCH_SIZE) brandTokens: Set<Token<BRAND>>,
        sessionData: SessionData,
    ): Map<Token<BRAND>, List<BrandPromoCollection>> {
        if (brandTokens.isEmpty()) return mapOf()

        return brandPromoCollectionFetcher.batchGetCatalogPromoCollectionsForRetailer(
            retailerToken = sessionData.retailerToken,
            brandTokens = brandTokens,
        )
    }
}
