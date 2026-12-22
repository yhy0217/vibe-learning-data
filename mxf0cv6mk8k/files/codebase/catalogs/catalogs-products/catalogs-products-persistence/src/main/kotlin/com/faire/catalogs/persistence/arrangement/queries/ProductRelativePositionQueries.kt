package com.faire.catalogs.persistence.arrangement.queries

import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePosition
import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePositionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val FIND_BY_PRODUCT_TOKENS_CHUNK_SIZE = 100

object ProductRelativePositionQueries :
    EntityQueries<DbCatalogProductRelativePosition>(DbCatalogProductRelativePosition::class.java) {
    fun singleOrNullByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductRelativePosition? {
        return session.createYawnCriteria(DbCatalogProductRelativePositionTable) { relativePositions ->
            addEq(relativePositions.productToken, productToken)
        }.uniqueResult()
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProductRelativePosition> {
        return productTokens.chunked(FIND_BY_PRODUCT_TOKENS_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbCatalogProductRelativePositionTable) { relativePositions ->
                addIn(relativePositions.productToken, chunk)
            }.list()
        }
    }
}
