package com.faire.catalogs.persistence.product_based_collections.queries

import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionItem
import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionItemTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object ProductBasedCollectionItemQueries {
    /**
     * Returns the product-based collection items that reference [productToken], or an empty list if it
     * belongs to no product-based collection. See [findAllByProductTokens] to resolve several products at once.
     */
    fun findAllByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogProductBasedCollectionItem> {
        return findAllByProductTokens(session, listOf(productToken))[productToken].orEmpty()
    }

    /**
     * Returns the product-based collection items that reference each of [productTokens], keyed by product
     * token. A product that belongs to no product-based collection is absent from the returned map.
     */
    fun findAllByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<DbCatalogProductBasedCollectionItem>> {
        if (productTokens.isEmpty()) return mapOf()

        return session.createYawnCriteria(DbCatalogProductBasedCollectionItemTable) { items ->
            addIn(items.productToken, productTokens)
        }.list()
            .groupBy { it.productToken }
    }

    fun findProductTokensByCollectionToken(
        session: ReadSession,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductBasedCollectionItemTable) { items ->
            addEq(items.productBasedCollectionToken, collectionToken)
            project(items.productToken)
        }.set()
    }
}
