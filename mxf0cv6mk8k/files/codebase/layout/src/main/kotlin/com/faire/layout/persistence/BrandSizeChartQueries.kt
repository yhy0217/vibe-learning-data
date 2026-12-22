package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Helper functions for querying the brand size chart table.
 */
internal object BrandSizeChartQueries : EntityQueries<DbBrandSizeChart>(DbBrandSizeChart::class.java) {

    fun getUrlForBrand(session: ReadSession, brandToken: Token<BRAND>): String? {
        return session.createYawnCriteria(DbBrandSizeChartTable) { row ->
            addEq(row.brandToken, brandToken)
            addEq(row.active, true)
        }.uniqueResult()?.documentUrl
    }
}
