// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductRelativePositionQueries {
    fun findByProductToken(session: ReadSession, productToken: Token<PRODUCT>): DbProductRelativePosition? {
        return session.createYawnCriteria(DbProductRelativePositionTable) { relativePositions ->
            addEq(relativePositions.productToken, productToken)
        }.uniqueResult()
    }

    fun findByProductTokens(session: ReadSession, productTokens: List<Token<PRODUCT>>): List<DbProductRelativePosition> {
        return session.createYawnCriteria(DbProductRelativePositionTable) { relativePositions ->
            addIn(relativePositions.productToken, productTokens)
        }.list()
    }

    fun getMinRelativePosition(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long? {
        return session.createYawnCriteria(DbProductRelativePositionTable) { relativePositions ->
            addEq(relativePositions.brandToken, brandToken)
        }.minValueOf { makerRelativePosition }
    }
}
