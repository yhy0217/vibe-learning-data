// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

/**
 * Reads the backend replica of product-level lead-time overrides ([DbBackendProductLeadTime]).
 *
 * Absence of an entry (or a deleted entry) for a product means no override applies for that product.
 * Deleted rows are excluded; the replication consumer still finds them via an unfiltered lookup so
 * that a restore event can update the same row.
 */
object BackendProductLeadTimeQueries {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbBackendProductLeadTime> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        return session.createYawnCriteria(DbBackendProductLeadTimeTable) { leadTime ->
            addIn(leadTime.productToken, productTokens)
            addEq(leadTime.deleted, false)
        }.list().associateBy { it.productToken }
    }

    fun findProductTokensWithActiveCustomizations(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbBackendProductCustomizationTable) { customization ->
            addIn(customization.productToken, productTokens)
            addEq(customization.active, true)
            project(customization.productToken)
        }.set()
    }
}
