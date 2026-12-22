package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbBrandPackagingAndHandlingCostCap].
 */
object BrandPackagingAndHandlingCostCapQueries {
    fun singleByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandPackagingAndHandlingCostCap? {
        return session.createYawnCriteria(DbBrandPackagingAndHandlingCostCapTable) { dbBrandPackagingAndHandlingCostCap ->
            addEq(dbBrandPackagingAndHandlingCostCap.brandToken, brandToken)
        }.uniqueResult()
    }
}
