package com.faire.layout.replication

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductLeadTime
import com.faire.layout.persistence.DbProductLeadTimeTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbProductLeadTime, ProductLeadTimeEvent, Token<PRODUCT>>() {
    override fun toEntityKey(event: ProductLeadTimeEvent): Token<PRODUCT> = event.productToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbProductLeadTime> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductLeadTimeTable) { leadTime ->
                    addIn(leadTime.productToken, chunk)
                }.list()
            }
            .associateBy { it.productToken }
    }
}
