package com.faire.catalogs.persistence.product_listing_quality.events

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationBatch
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationBatchQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationBatchEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class ProductListingQualityRecommendationBatchEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbCatalogProductListingQualityRecommendationBatch,
        ProductListingQualityRecommendationBatchEvent,
        >() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductListingQualityRecommendationBatchEvent,
    ): DbCatalogProductListingQualityRecommendationBatch? {
        return ProductListingQualityRecommendationBatchQueries.findByTokenOrNull(
            session,
            event.token,
        )
    }
}
