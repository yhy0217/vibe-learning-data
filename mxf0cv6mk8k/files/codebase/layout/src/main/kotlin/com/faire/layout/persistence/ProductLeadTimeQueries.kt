package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Reads the Layout replica of product-level lead-time overrides ([DbProductLeadTime]).
 *
 * Absence of an entry (or a deleted entry) for a product means no override applies for that product.
 * Deleted rows are excluded here; [com.faire.layout.replication.ProductLeadTimeEventConsumer] still
 * finds them via an unfiltered lookup so that a restore event can update the same row.
 *
 * Rows with only one of the two bounds set are returned as-is: requiring both bounds is a read-path
 * decision owned by the caller, not by this query.
 */
internal object ProductLeadTimeQueries {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbProductLeadTime> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        return session.createYawnCriteria(DbProductLeadTimeTable) { leadTime ->
            addIn(leadTime.productToken, productTokens)
            addEq(leadTime.deleted, false)
        }.list().associateBy { it.productToken }
    }
}
