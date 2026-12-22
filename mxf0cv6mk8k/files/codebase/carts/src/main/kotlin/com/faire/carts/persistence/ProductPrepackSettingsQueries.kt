package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductPrepackSettingsQueries {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductPrepackSettings> {
        if (productTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbProductPrepackSettingsTable) { settings ->
            addIn(settings.productToken, productTokens)
        }.list()
    }
}
