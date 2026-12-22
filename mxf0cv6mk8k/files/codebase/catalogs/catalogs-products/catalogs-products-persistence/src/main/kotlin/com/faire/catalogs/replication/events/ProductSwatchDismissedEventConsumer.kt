package com.faire.catalogs.replication.events

import com.faire.catalogs.persistence.entities.DbCatalogProductSwatchPromotionBannerDismissed
import com.faire.catalogs.persistence.queries.ProductSwatchPromotionBannerDismissedQueries
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.ProductSwatchDismissedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SWATCHES)
internal class ProductSwatchDismissedEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCatalogProductSwatchPromotionBannerDismissed, ProductSwatchDismissedEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductSwatchDismissedEvent,
    ): DbCatalogProductSwatchPromotionBannerDismissed? {
        return ProductSwatchPromotionBannerDismissedQueries.getByProductTokenOrNull(session, event.productToken)
    }
}
