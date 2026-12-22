package com.faire.catalogs.persistence.fulfillment.queries

import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferencesTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductOptionFulfillmentPreferencesQueries :
    EntityQueries<DbCatalogProductOptionFulfillmentPreferences>
    (DbCatalogProductOptionFulfillmentPreferences::class.java) {

    fun findByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOptionFulfillmentPreferences> {
        if (tokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentPreferencesTable) { entity ->
            addIn(entity.productOptionToken, tokens)
        }.list()
    }
}
