package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerBrandVolumeBasedDiscountStatusQueries {

    fun findRetailerBrandVolumeBasedDiscountStatusForBrands(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): List<DbRetailerBrandVolumeBasedDiscountStatus> {
        return session.createYawnCriteria(DbRetailerBrandVolumeBasedDiscountStatusTable) { dbEntity ->
            addEq(dbEntity.retailerToken, retailerToken)
            addIn(dbEntity.brandToken, brandTokens)
            addIn(dbEntity.year, years)
        }.list()
    }
}
