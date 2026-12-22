package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerBrandYearlyStatsQueries {
    fun findRetailerYearlyStatsForBrands(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): List<DbRetailerBrandYearlyStats> {
        return session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { yearlyStats ->
            addEq(yearlyStats.retailerToken, retailerToken)
            addIn(yearlyStats.brandToken, brandTokens)
            addIn(yearlyStats.year, years)
        }.list()
    }
}
