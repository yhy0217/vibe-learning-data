package com.faire.product.fulfillment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BackendProductOptionFulfillmentPreferencesQueries :
    EntityQueries<DbBackendProductOptionFulfillmentPreferences>(DbBackendProductOptionFulfillmentPreferences::class.java) {

    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbBackendProductOptionFulfillmentPreferences> {
        if (productOptionTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbBackendProductOptionFulfillmentPreferencesTable) { preferences ->
            addIn(preferences.productOptionToken, productOptionTokens)
        }.list()
    }
}
