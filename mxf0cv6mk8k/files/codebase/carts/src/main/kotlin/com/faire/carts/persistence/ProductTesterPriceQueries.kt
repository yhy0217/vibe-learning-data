package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductTesterPriceQueries {
    fun getProductTesterPricesForCartItemIssuesValidation(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<DbProductTesterPrice>> {
        return session.createYawnCriteria(DbProductTesterPriceTable) { testerPrice ->
            addIn(testerPrice.cid.productToken, productTokens)
        }.list().groupBy { it.cid.productToken }
    }
}
