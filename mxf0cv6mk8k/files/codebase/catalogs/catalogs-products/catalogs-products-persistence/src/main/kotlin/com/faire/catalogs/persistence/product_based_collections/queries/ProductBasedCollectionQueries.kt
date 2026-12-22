package com.faire.catalogs.persistence.product_based_collections.queries

import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

object ProductBasedCollectionQueries {
    fun findBrandTokenByToken(
        session: ReadSession,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbCatalogProductBasedCollectionTable) { collections ->
            addEq(collections.token, collectionToken)
            project(collections.brandToken)
        }.uniqueResult()
    }
}
