package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

internal object RetailerVendorUploadMatchQueries {
    fun findBrandTokensByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): List<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbRetailerVendorUploadMatchTable) { matches ->
            addEq(matches.retailerToken, retailerToken)
            addEq(matches.deleted, false)
            project(matches.brandToken)
        }.distinct().list()
    }
}
