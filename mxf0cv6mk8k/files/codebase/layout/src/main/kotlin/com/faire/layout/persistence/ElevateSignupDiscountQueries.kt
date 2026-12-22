package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ElevateSignupDiscountQueries {
    fun findByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DbElevateSignupDiscount? {
        return session.createYawnCriteria(DbElevateSignupDiscountTable) { row ->
            addEq(row.cid.retailerToken, retailerToken)
            addEq(row.cid.brandToken, brandToken)
        }.uniqueResult()
    }
}
