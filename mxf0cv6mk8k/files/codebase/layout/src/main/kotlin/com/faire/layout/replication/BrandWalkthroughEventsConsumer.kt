package com.faire.layout.replication

import com.faire.brands.BrandWalkthroughEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandWalkthrough
import com.faire.layout.persistence.DbBrandWalkthroughTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@Singleton
internal class BrandWalkthroughEventsConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandWalkthrough, BrandWalkthroughEvent, Token<BRAND>>() {
    override fun toEntityKey(event: BrandWalkthroughEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandWalkthrough> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandWalkthroughTable) { row ->
                    addIn(row.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
