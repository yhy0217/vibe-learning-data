package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.layout.persistence.DbBrandExclusivityMinimum
import com.faire.layout.persistence.DbBrandExclusivityMinimumTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandExclusivityMinimumEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandExclusivityMinimum, BrandExclusivityMinimumEvent, Token<BRAND>>() {

    override fun toEntityKey(event: BrandExclusivityMinimumEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandExclusivityMinimum> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandExclusivityMinimumTable) { brandExclusivityMinimum ->
                    addIn(brandExclusivityMinimum.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
