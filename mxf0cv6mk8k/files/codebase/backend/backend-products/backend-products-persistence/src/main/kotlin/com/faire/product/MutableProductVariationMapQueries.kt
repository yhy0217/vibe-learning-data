// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object MutableProductVariationMapQueries :
    EntityQueries<DbBackendProductVariationMap>(DbBackendProductVariationMap::class.java) {
    fun singleByProductToken(session: ReadSession, productToken: Token<PRODUCT>): DbBackendProductVariationMap {
        return singleOrNullByProductToken(session, productToken) ?: throw notFound(entityToken = productToken)
    }

    fun singleOrNullByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbBackendProductVariationMap? {
        return session.createYawnCriteria(DbBackendProductVariationMapTable) { variationMaps ->
            addEq(variationMaps.productToken, productToken)
        }.uniqueResult()
    }

    fun findSourceVersionByProductToken(session: ReadSession, productToken: Token<PRODUCT>): Long {
        return session.createYawnProjectedCriteria(DbBackendProductVariationMapTable) { variationMaps ->
            addEq(variationMaps.productToken, productToken)
            project(variationMaps.sourceVersion)
        }.uniqueResult() ?: throw notFound(entityToken = productToken)
    }
}
