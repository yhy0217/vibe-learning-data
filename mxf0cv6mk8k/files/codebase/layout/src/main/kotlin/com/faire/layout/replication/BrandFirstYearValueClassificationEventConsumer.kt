package com.faire.layout.replication

import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandFirstYearValueClassification
import com.faire.layout.persistence.DbBrandFirstYearValueClassificationTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class BrandFirstYearValueClassificationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBrandFirstYearValueClassification,
        BrandFirstYearValueClassificationEvent,
        Token<BRAND>,
        >() {

    override fun toEntityKey(event: BrandFirstYearValueClassificationEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandFirstYearValueClassification> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandFirstYearValueClassificationTable) { row ->
                    addIn(row.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
