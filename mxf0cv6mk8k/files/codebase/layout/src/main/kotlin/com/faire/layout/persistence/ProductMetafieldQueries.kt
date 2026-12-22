package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductMetafieldQueries {
    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbProductMetafield> {
        return session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
            addEq(metafields.productToken, productToken)
            addEq(metafields.deleted, false)
        }.list()
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductMetafield> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
            addIn(metafields.productToken, productTokens)
            addEq(metafields.deleted, false)
        }.list()
    }
}
