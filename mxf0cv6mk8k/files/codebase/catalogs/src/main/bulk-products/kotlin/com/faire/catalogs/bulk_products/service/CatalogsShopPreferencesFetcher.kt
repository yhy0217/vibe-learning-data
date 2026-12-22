package com.faire.catalogs.bulk_products.service

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.persistence.queries.ShopPreferencesQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.proto.data.ShopPreferences
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsShopPreferencesFetcher @Inject constructor(
    private val transactor: Transactor,
) : ShopPreferencesFetcher {
    override fun get(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, ShopPreferences> {
        if (brandTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            brandTokens.toSet().mapNotNull { brandToken ->
                val dbShopPreferences = ShopPreferencesQueries.getShopPreferencesOrNull(session, brandToken)
                    ?: return@mapNotNull null
                brandToken to ShopPreferences(
                    brandToken = brandToken.id,
                    useCustomProductSort = dbShopPreferences.useCustomProductSort ?: false,
                    productImageTags = dbShopPreferences.productImageTags,
                )
            }.toMap()
        }
    }
}
