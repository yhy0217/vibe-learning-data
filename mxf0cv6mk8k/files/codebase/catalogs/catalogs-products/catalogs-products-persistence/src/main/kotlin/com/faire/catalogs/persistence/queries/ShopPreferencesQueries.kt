package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogShopPreferences
import com.faire.catalogs.persistence.replicated.entities.DbCatalogShopPreferencesTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object ShopPreferencesQueries {
    fun getShopPreferencesOrNull(session: ReadSession, brandToken: Token<BRAND>): DbCatalogShopPreferences? {
        return session.createYawnCriteria(DbCatalogShopPreferencesTable) { shopPreferences ->
            addEq(shopPreferences.brandToken, brandToken)
        }.uniqueResult()
    }

    fun getProductImageTags(session: ReadSession, brandToken: Token<BRAND>): String? {
        return session.createYawnProjectedCriteria(DbCatalogShopPreferencesTable) { shopPreferences ->
            addEq(shopPreferences.brandToken, brandToken)
            project(shopPreferences.productImageTags)
        }.uniqueResult()
    }
}
