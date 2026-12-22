package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerExclusivityZoneQueries :
    EntityQueries<DbRetailerExclusivityZone>(DbRetailerExclusivityZone::class.java) {
    fun singleOrNullByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): DbRetailerExclusivityZone? {
        return session.createYawnCriteria(DbRetailerExclusivityZoneTable) { zones ->
            addEq(zones.retailerToken, retailerToken)
        }.uniqueResult()
    }
}
