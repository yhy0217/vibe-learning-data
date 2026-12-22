package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductOptionInventoryUnitQueries {
    fun getAvailableUnitsForCartItemIssuesValidation(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<DbProductOptionInventoryUnit>> {
        return session.createYawnCriteria(DbProductOptionInventoryUnitTable) { unit ->
            addIn(unit.productOptionToken, productOptionTokens)
        }.list().groupBy { it.productOptionToken }
    }
}
