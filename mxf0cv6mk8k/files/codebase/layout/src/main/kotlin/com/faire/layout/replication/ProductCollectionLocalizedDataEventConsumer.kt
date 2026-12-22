package com.faire.layout.replication

import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductCollection
import com.faire.layout.persistence.DbProductCollection_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductCollectionLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbProductCollection.DbLocalizedData, ProductCollectionLocalizedDataEvent>() {
    override fun shouldConsume(event: ProductCollectionLocalizedDataEvent): Boolean = true

    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductCollectionLocalizedDataEvent,
    ): DbProductCollection.DbLocalizedData? {
        return session.createYawnCriteria(DbProductCollection_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.productCollectionToken, event.parentToken)
            addEq(localizedData.cid.localeId, event.localeKey)
        }.uniqueResult()
    }
}
