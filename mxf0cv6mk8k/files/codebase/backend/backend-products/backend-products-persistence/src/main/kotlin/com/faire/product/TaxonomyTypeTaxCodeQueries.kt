// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Batch queries for taxonomy type to Avalara tax code mappings.
 */
object TaxonomyTypeTaxCodeQueries {

    /**
     * Returns Avalara tax codes for the given taxonomy type tokens.
     * Only includes taxonomy types that have a mapping in [DbBackendTaxonomyTypeAvalaraTaxCode].
     * Missing mappings are omitted from the result.
     */
    fun findByTaxonomyTypeTokens(
        session: ReadSession,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, String> {
        if (taxonomyTypeTokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbBackendTaxonomyTypeAvalaraTaxCodeTable) { codes ->
            addIn(codes.taxonomyTypeToken, taxonomyTypeTokens)
        }.list()
            .associate { it.taxonomyTypeToken to it.avalaraTaxCode }
    }
}
