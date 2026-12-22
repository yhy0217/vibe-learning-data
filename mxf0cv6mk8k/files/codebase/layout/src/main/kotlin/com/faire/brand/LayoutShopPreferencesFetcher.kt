package com.faire.brand

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.ShopPreferencesQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.ShopPreferences
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutShopPreferencesFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : ShopPreferencesFetcher {

    override fun get(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, ShopPreferences> {
        if (brandTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.findByTokens(session, brandTokens)
                .associate { it.brandToken to wireAdapter.toWire(it) }
        }
    }
}
