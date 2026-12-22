package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

object CartsRetailerAccountQueries {
    fun getUpmarketPlusRetailerStatusByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): CartsUpmarketPlusRetailerStatus? {
        return session.createYawnProjectedCriteria(DbRetailerAccountTable) { retailerAccounts ->
            addEq(retailerAccounts.retailerToken, retailerToken)
            project(
                CartsUpmarketPlusRetailerStatusProjection.create(
                    isUpmarketPlusRetailer = retailerAccounts.isUpmarketPlusRetailer,
                    isCertificateOfInsuranceRequired = retailerAccounts.isCertificateOfInsuranceRequired,
                    emailDomain = retailerAccounts.emailDomain,
                    franchiseType = retailerAccounts.franchiseType,
                ),
            )
        }.uniqueResult()
    }
}
