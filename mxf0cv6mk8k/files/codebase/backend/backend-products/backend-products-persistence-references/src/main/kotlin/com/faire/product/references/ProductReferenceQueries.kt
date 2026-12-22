// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.references

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductReferenceQueries : EntityWithTokenQueries<DbProductReference, PRODUCT>(DbProductReference::class.java) {

    fun singleByTokenForId(session: ReadSession, token: Token<PRODUCT>): DbProductReferenceById {
        return session.createYawnCriteria(DbProductReferenceByIdTable) { productReferences ->
            addEq(productReferences.token, token)
        }.uniqueResult()
            ?: throw notFound(message = "Product with token $token not found")
    }

    fun allByTokensForId(
        session: ReadSession,
        tokens: Set<Token<PRODUCT>>,
    ): Set<DbProductReferenceById> {
        return session.createYawnCriteria(DbProductReferenceByIdTable) { productReferences ->
            addIn(productReferences.token, tokens)
        }.set()
    }
}
