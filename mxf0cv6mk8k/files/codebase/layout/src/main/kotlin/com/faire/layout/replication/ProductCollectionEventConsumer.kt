package com.faire.layout.replication

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.flatMapToSet
import com.faire.core.event.RawBatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductCollection
import com.faire.layout.persistence.DbProductCollectionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductCollectionEventConsumer @Inject constructor(
    private val layoutPrePackUtilsDataLoader: LayoutPrePackUtilsDataLoader,
) :
    RawBatchReplicatedEntityEventConsumer<DbProductCollection, ProductCollectionEvent, Token<PREPACK>>() {
    override fun toEntityKey(event: ProductCollectionEvent): Token<PREPACK> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, DbProductCollection> {
        return session.createYawnCriteria(DbProductCollectionTable) { productCollection ->
            addIn(productCollection.token, entityKeys)
        }.list().associateBy { it.token }
    }

    override fun consumeBatch(events: List<ProductCollectionEvent>) {
        super.consumeBatch(events)
        layoutPrePackUtilsDataLoader.invalidateCache(
            events.flatMapToSet { event ->
                event.prepackItems.map { it.productToken }
            },
        )
    }
}
