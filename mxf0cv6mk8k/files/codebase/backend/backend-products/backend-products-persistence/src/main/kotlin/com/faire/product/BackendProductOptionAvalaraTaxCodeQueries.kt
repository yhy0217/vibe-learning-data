// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BackendProductOptionAvalaraTaxCodeQueries :
    EntityQueries<DbBackendProductOptionAvalaraTaxCode>(DbBackendProductOptionAvalaraTaxCode::class.java) {

    fun singleOrNullByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbBackendProductOptionAvalaraTaxCode? {
        return session.createYawnCriteria(DbBackendProductOptionAvalaraTaxCodeTable) { rows ->
            addEq(rows.productOptionToken, productOptionToken)
        }.uniqueResult()
    }
}
