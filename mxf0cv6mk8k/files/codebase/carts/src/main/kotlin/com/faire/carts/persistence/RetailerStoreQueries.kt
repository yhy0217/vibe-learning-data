package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerStoreQueries :
    EntityWithTokenQueries<DbRetailerStore, RETAILER_STORE>(DbRetailerStore::class.java) {
    fun findDefaultStoreForRetailer(session: ReadSession, retailerToken: Token<RETAILER>): DbRetailerStore? {
        return session.createYawnCriteria(DbRetailerStoreTable) { retailerStores ->
            addEq(retailerStores.retailerToken, retailerToken)
            addEq(retailerStores.default, true)
            addEq(retailerStores.deleted, false)
        }.uniqueResult()
    }
}
