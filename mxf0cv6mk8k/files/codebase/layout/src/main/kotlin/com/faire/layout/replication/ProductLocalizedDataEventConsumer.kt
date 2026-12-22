package com.faire.layout.replication

import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct_DbLocalizedDataTable
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductLocalizedDataEventConsumer @Inject constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
) :
    ReplicatedEntityEventConsumer<DbProduct.DbLocalizedData, ProductLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductLocalizedDataEvent,
    ): DbProduct.DbLocalizedData? {
        return session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.productToken, event.parentToken)
            addEq(localizedData.cid.localeId, event.localeKey)
        }.uniqueResult()
    }

    override fun consume(event: ProductLocalizedDataEvent) {
        super.consume(event)
        // Invalidate cache after updating the database entity
        localizedProductDataProvider.invalidate(event.parentToken, event.localeKey)
    }
}
