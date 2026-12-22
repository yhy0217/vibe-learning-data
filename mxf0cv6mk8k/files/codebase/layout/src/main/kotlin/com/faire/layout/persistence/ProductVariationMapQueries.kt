package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductVariationMapQueries :
    EntityQueries<DbLayoutProductVariationMap>(DbLayoutProductVariationMap::class.java) {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbLayoutProductVariationMap> {
        if (productTokens.size > maxNumberOfElementsPerInClause()) {
            logger.warn(IllegalArgumentException(), "Can't use ${productTokens.size} args for IN clause")
        }

        return session.createYawnCriteria(DbLayoutProductVariationMapTable) { map ->
            addIn(map.productToken, productTokens)
        }.list()
    }
}
