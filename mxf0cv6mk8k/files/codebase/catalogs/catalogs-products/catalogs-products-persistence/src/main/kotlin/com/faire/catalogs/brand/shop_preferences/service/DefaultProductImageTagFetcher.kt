package com.faire.catalogs.brand.shop_preferences.service

import com.faire.catalogs.persistence.queries.ShopPreferencesQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class DefaultProductImageTagFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getDefaultProductImageTag(brandToken: Token<BRAND>): String? {
        return transactor.callPrimaryReadOnly { session ->
            ShopPreferencesQueries.getProductImageTags(session, brandToken)
        }
    }
}
