package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object NextOrderReturnEligibilityQueries {

    fun retailerHasActiveNextOrderEligibility(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbNextOrderReturnEligibilityTable) { eligibility ->
            addEq(eligibility.retailerToken, retailerToken)
            addEq(eligibility.state, NextOrderReturnEligibility.State.ACTIVE)
        }.exists()
    }

    fun singleOrNullByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DbNextOrderReturnEligibility? {
        return session.createYawnCriteria(DbNextOrderReturnEligibilityTable) { eligibility ->
            addEq(eligibility.retailerToken, retailerToken)
            addEq(eligibility.brandToken, brandToken)
        }.uniqueResult()
    }
}
