package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductPrepackSettingsQueries {
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbProductPrepackSettings> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        return session.createYawnCriteria(DbProductPrepackSettingsTable) { settings ->
            addIn(settings.productToken, productTokens)
        }.list().associateBy { it.productToken }
    }
}
