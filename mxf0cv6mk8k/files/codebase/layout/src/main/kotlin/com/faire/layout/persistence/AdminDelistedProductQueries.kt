package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import org.joda.time.DateTime

internal object AdminDelistedProductQueries : EntityQueries<DbAdminDelistedProduct>(
    entityClass = DbAdminDelistedProduct::class.java,
) {
    fun singleOrNullByProductTokenAndDelistedAt(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        delistedAt: DateTime,
    ): DbAdminDelistedProduct? {
        return session.createYawnCriteria(DbAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.productToken, productToken)
            addEq(delistedProducts.delistedAt, delistedAt)
        }.uniqueResult()
    }

    fun isProductDelisted(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.productToken, productToken)
            addIsNull(delistedProducts.relistedAt)
        }.exists()
    }

    fun findDelistedProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return productTokens.chunked(ProductsQueries.maxNumbersOfTokensPerQuery()).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbAdminDelistedProductTable) { delistedProducts ->
                addIn(delistedProducts.productToken, chunk)
                addIsNull(delistedProducts.relistedAt)
                project(delistedProducts.productToken)
            }.list()
        }
    }
}
