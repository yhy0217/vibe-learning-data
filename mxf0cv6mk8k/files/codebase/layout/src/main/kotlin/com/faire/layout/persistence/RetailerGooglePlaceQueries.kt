package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

/**
 * Queries for [DbRetailerGooglePlace] in Layout.
 */
internal object RetailerGooglePlaceQueries : EntityQueries<DbRetailerGooglePlace>(DbRetailerGooglePlace::class.java) {
    fun singleOrNullByRetailerAndRetailerStoreToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerStoreToken: Token<RETAILER_STORE>,
    ): DbRetailerGooglePlace? {
        return session.createYawnCriteria(DbRetailerGooglePlaceTable) { retailerGooglePlace ->
            addEq(retailerGooglePlace.cid.retailerToken, retailerToken)
            addEq(retailerGooglePlace.cid.retailerStoreToken, retailerStoreToken)
        }.uniqueResult()
    }

    fun getRetailerGoogleStoreType(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): String? {
        return session.createYawnProjectedCriteria(DbRetailerGooglePlaceTable) { retailerGooglePlace ->
            addEq(retailerGooglePlace.cid.retailerToken, retailerToken)
            addIsNotNull(retailerGooglePlace.primaryGoogleStoreType)
            project(retailerGooglePlace.primaryGoogleStoreType)
        }.maxBy { createdAt }
    }
}
