package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCodeTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductOptionAvalaraTaxCodeQueries {
    fun findByProductOptionTokenOrNull(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbProductOptionAvalaraTaxCode? {
        return session.createYawnCriteria(DbProductOptionAvalaraTaxCodeTable) { t ->
            addEq(t.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbProductOptionAvalaraTaxCode> {
        if (productOptionTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbProductOptionAvalaraTaxCodeTable) { t ->
            addIn(t.productOptionToken, productOptionTokens)
        }.list()
    }
}
