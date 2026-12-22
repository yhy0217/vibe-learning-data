// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BackendProductPrepackSettingsQueries {

    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbBackendProductPrepackSettings? {
        return session.createYawnCriteria(DbBackendProductPrepackSettingsTable) { settings ->
            addEq(settings.productToken, productToken)
        }.uniqueResult()
    }
}
