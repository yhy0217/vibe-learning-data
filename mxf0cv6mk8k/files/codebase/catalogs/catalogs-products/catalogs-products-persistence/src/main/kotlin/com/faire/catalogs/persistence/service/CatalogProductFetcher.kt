package com.faire.catalogs.persistence.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotNull
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CatalogProductFetcher @Inject constructor() {
    fun findReferenceByToken(session: ReadSession, token: Token<PRODUCT>): DbProductReference {
        return ProductQueries.referenceByToken(session, token)
    }

    fun reference(session: ReadSession, product: DbCatalogProduct): DbProductReference {
        return product.toProductReference()
    }

    fun findMutableByToken(session: WriteSession, token: Token<PRODUCT>): DbCatalogProduct {
        return ProductQueries.findByToken(session, token)
    }

    fun findMutableByTokenOrNull(session: WriteSession, token: Token<PRODUCT>): DbCatalogProduct? {
        return ProductQueries.findByTokenOrNull(session, token)
    }

    fun findMutableByTokens(
        session: WriteSession,
        tokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProduct> {
        return ProductQueries.findByTokens(session, tokens)
    }

    fun findByToken(session: ReadSession, token: Token<PRODUCT>): DbCatalogProduct {
        return ProductQueries.findByToken(session, token)
    }

    fun findByTokenOrNull(session: ReadSession, token: Token<PRODUCT>): DbCatalogProduct? {
        return ProductQueries.findByTokenOrNull(session, token)
    }

    fun findByTokens(session: ReadSession, tokens: Collection<Token<PRODUCT>>): List<DbCatalogProduct> {
        return ProductQueries.findByTokens(session, tokens)
    }

    fun findByTokensAndAssociate(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbCatalogProduct> {
        return findByTokens(session, tokens).associateBy { it.token }
    }

    fun findByTokenForBrand(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean,
    ): DbCatalogProduct? {
        return ProductQueries.singleOrNullByTokenAndBrand(session, productToken, brandToken, includeDeleted)
    }

    fun findUndeletedProductTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int?,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isNotDeleted(products)
            project(products.token)
        }.distinct().applyIfNotNull(maxResults) { maxResults(it) }.list()
    }

    fun findByIdempotenceTokenOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        idempotenceToken: String,
    ): DbCatalogProduct? {
        return ProductQueries.singleByIdempotenceTokenOrNull(session, brandToken, idempotenceToken)
    }
}
