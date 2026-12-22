package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbRetailerOrderTimestamp] in Cart.
 */
internal object RetailerOrderTimestampQueries : EntityQueries<DbRetailerOrderTimestamp>(
    DbRetailerOrderTimestamp::class.java,
) {
    fun singleOrNullByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): DbRetailerOrderTimestamp? {
        return session.createYawnCriteria(DbRetailerOrderTimestampTable) { retailerOrderTimestamp ->
            addEq(retailerOrderTimestamp.retailerToken, retailerToken)
        }.uniqueResult()
    }
}
