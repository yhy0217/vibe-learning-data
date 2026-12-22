package com.faire.catalogs.persistence.product_listing_quality.events

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityMetrics
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityMetricsQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductListingQualityMetricsEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbCatalogProductListingQualityMetrics,
        ProductListingQualityMetricsEvent,
        >() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductListingQualityMetricsEvent,
    ): DbCatalogProductListingQualityMetrics? {
        return ProductListingQualityMetricsQueries.getOrNullByProductToken(
            session = session,
            productToken = event.productToken,
        )
    }
}
