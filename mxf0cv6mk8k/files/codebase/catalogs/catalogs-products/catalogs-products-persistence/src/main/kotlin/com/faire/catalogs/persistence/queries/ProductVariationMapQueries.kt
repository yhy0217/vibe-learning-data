package com.faire.catalogs.persistence.queries

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder

object ProductVariationMapQueries :
    EntityQueries<DbCatalogProductVariationMap>(DbCatalogProductVariationMap::class.java) {
    fun singleByProductToken(session: ReadSession, productToken: Token<PRODUCT>): DbCatalogProductVariationMap {
        return singleOrNullByProductToken(session, productToken) ?: throw notFound(entityToken = productToken)
    }

    fun singleOrNullByProductToken(session: ReadSession, productToken: Token<PRODUCT>): DbCatalogProductVariationMap? {
        return byProductToken(session, productToken).uniqueResult()
    }

    fun singleOrNullByProductTokenForUpdateNoWait(
        session: WriteSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductVariationMap? {
        return byProductToken(session, productToken).forUpdateNoWait().uniqueResult()
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProductVariationMap> {
        if (productTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductVariationMapTable) { map ->
            addIn(map.productToken, productTokens)
        }.list()
    }

    private fun byProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): EntityYawnQueryBuilder<DbCatalogProductVariationMap, *> {
        return session.createYawnCriteria(DbCatalogProductVariationMapTable) { map ->
            addEq(map.productToken, productToken)
        }
    }
}
