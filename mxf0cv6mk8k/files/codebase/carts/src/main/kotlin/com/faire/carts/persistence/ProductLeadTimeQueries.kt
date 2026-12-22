package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductLeadTimeQueries {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductLeadTime> {
        if (productTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbProductLeadTimeTable) { leadTime ->
            addIn(leadTime.productToken, productTokens.toList())
            addEq(leadTime.deleted, false)
        }.list()
    }
}
