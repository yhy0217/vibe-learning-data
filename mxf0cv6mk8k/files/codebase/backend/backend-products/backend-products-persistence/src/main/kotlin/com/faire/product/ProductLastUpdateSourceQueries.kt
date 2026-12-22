// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductLastUpdateSourceQueries :
    EntityQueries<DbProductLastUpdateSource>(DbProductLastUpdateSource::class.java) {
    fun findLastUpdateSourceForProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductLastUpdateSource? {
        return session.createYawnCriteria(DbProductLastUpdateSourceTable) { productLastUpdateSources ->
            addEq(productLastUpdateSources.productToken, productToken)
        }.uniqueResult()
    }
}
