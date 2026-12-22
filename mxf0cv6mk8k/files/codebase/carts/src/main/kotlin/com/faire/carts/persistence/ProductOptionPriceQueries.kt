package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductOptionPriceQueries {
    fun getProductOptionPricesForCartItemIssuesValidation(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<DbProductOptionPrice>> {
        return session.createYawnCriteria(DbProductOptionPriceTable) { price ->
            addIn(price.cid.productOptionToken, productOptionTokens)
        }.list().groupBy { it.cid.productOptionToken }
    }
}
