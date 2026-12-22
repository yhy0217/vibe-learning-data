// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Batch queries for product option to Avalara tax code mappings.
 */
object ProductOptionTaxCodeQueries {

    /**
     * Returns Avalara tax codes for the given product option tokens.
     * Only includes product options that have an explicit mapping in [DbBackendProductOptionAvalaraTaxCode].
     * Missing mappings are omitted from the result.
     */
    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, String> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbBackendProductOptionAvalaraTaxCodeTable) { rows ->
            addIn(rows.productOptionToken, productOptionTokens)
        }.list()
            .associate { it.productOptionToken to it.avalaraTaxCode }
    }
}
