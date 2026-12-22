package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductBasedCollection
import com.faire.layout.persistence.DbProductBasedCollection_DbLocalizedDataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionLocalizedDataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductBasedCollectionLocalizedDataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbProductBasedCollection.DbLocalizedData, ProductBasedCollectionLocalizedDataEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductBasedCollectionLocalizedDataEvent,
    ): DbProductBasedCollection.DbLocalizedData? {
        return session.createYawnCriteria(DbProductBasedCollection_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.cid.productBasedCollectionToken, event.parentToken)
            addEq(localizedData.cid.localeId, event.localeKey)
        }.uniqueResult()
    }
}
