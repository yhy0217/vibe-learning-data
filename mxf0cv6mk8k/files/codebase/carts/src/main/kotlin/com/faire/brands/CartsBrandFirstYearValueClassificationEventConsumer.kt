package com.faire.brands

import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandFirstYearValueClassification
import com.faire.carts.persistence.DbBrandFirstYearValueClassificationTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsBrandFirstYearValueClassificationEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbBrandFirstYearValueClassification,
    BrandFirstYearValueClassificationEvent,
    Token<BRAND>,
    >() {

    override fun toEntityKey(event: BrandFirstYearValueClassificationEvent): Token<BRAND> = event.brandToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandFirstYearValueClassification> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandFirstYearValueClassificationTable) { classification ->
                    addIn(classification.brandToken, chunk)
                }
                    .list()
            }
            .associateBy { it.brandToken }
    }
}
