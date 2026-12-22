package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductBasedCollection
import com.faire.layout.persistence.DbProductBasedCollectionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductBasedCollectionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProductBasedCollection,
        ProductBasedCollectionEvent,
        Token<PRODUCT_BASED_COLLECTION>,
        >() {

    override fun toEntityKey(event: ProductBasedCollectionEvent): Token<PRODUCT_BASED_COLLECTION> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_BASED_COLLECTION>>,
    ): Map<Token<PRODUCT_BASED_COLLECTION>, DbProductBasedCollection> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                    addIn(collections.token, chunk)
                }.list()
            }
            .associateBy { it.token }
    }
}
