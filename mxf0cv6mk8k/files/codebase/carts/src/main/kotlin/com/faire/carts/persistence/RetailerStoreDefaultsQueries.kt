package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerStoreDefaultsQueries {
    fun findByRetailerStoreToken(session: ReadSession, retailerStoreToken: Token<RETAILER_STORE>): DbRetailerStoreDefaults? {
        return session.createYawnCriteria(DbRetailerStoreDefaultsTable) { retailerStoreDefaults ->
            addEq(retailerStoreDefaults.retailerStoreToken, retailerStoreToken)
        }.uniqueResult()
    }
}
