// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

object ProductMadeInQueries {
    fun getMadeInCountriesForBrand(session: ReadSession, brandToken: Token<BRAND>): Set<Country> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addIsNotNull(products.madeInCountry)
            isPublishedAndForSale(products)

            project(products.madeInCountry)
        }.distinct().set().asSequence().filterNotNull().toSet()
    }
}
