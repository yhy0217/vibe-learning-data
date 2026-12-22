package com.faire.layout.replication

import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutProductOrderabilityCounts
import com.faire.layout.persistence.DbLayoutProductOrderabilityCountsTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductOrderabilityCountsEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbLayoutProductOrderabilityCounts,
    ProductOrderabilityCountsEvent,
    Token<PRODUCT>,
    >() {
    override fun toEntityKey(event: ProductOrderabilityCountsEvent): Token<PRODUCT> = event.productToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbLayoutProductOrderabilityCounts> {
        return entityKeys.chunked(CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
                    addIn(row.productToken, chunk)
                }.list()
            }
            .associateBy { it.productToken }
    }
}
