package com.faire.catalogs.persistence.replicated.events

import com.faire.brand.faire_plus.BrandFairePlusDetailsEvent
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetails
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetailsTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class BrandFairePlusDetailsEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbCatalogBrandFairePlusDetails,
    BrandFairePlusDetailsEvent,
    Token<BRAND>,
    >() {

    override fun toEntityKey(event: BrandFairePlusDetailsEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbCatalogBrandFairePlusDetails> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCatalogBrandFairePlusDetailsTable) { details ->
                    addIn(details.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
