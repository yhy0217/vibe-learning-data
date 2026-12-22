// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BackendTaxonomyTypeAvalaraTaxCodeQueries :
    EntityQueries<DbBackendTaxonomyTypeAvalaraTaxCode>(DbBackendTaxonomyTypeAvalaraTaxCode::class.java) {

    fun singleOrNullByTaxonomyTypeToken(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): DbBackendTaxonomyTypeAvalaraTaxCode? {
        return session.createYawnCriteria(DbBackendTaxonomyTypeAvalaraTaxCodeTable) { rows ->
            addEq(rows.taxonomyTypeToken, taxonomyTypeToken)
        }.uniqueResult()
    }
}
