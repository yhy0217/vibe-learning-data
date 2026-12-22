package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSource
import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSourceTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductCreationSourceQueries {
    fun singleOrNullByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductCreationSource? {
        return session.createYawnCriteria(DbCatalogProductCreationSourceTable) { productCreationSources ->
            addEq(productCreationSources.productToken, productToken)
        }.uniqueResult()
    }

    fun existsByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductCreationSourceTable) { productCreationSources ->
            addEq(productCreationSources.productToken, productToken)
        }.exists()
    }

    fun findCreationSourceForProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbCatalogProductCreationSource> {
        val creationSources = session.createYawnCriteria(DbCatalogProductCreationSourceTable) { productCreationSources ->
            addIn(productCreationSources.productToken, productTokens)
        }.list()
        return creationSources.associateBy { it.productToken }
    }
}
