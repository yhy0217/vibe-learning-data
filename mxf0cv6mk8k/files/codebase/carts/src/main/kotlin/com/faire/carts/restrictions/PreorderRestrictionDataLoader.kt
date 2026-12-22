package com.faire.carts.restrictions

import com.faire.carts.cache.getBrands
import com.faire.carts.sessions.CurrentSessionInfoProvider
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireCache
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreorderRestrictionDataLoader @Inject constructor(
    private val currentSessionInfoProvider: CurrentSessionInfoProvider,
    private val preorderableProductUtils: PreorderableProductUtils,
    private val wireCache: WireCache,
) : PreorderRestrictionChecker.DataLoader {

    override fun loadCanViewPreorders(
        cartRetailer: CartRetailer?,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        val preorderableProductUtilsUser = currentSessionInfoProvider.getPreorderableProductUtilsUser(cartRetailer)
        return preorderableProductUtils.currentSessionCanViewPreorderableProducts(
            preorderableProductUtilsUser,
            brandTokens,
        )
    }

    override fun loadBrandNames(
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, String> {
        return wireCache.getBrands(brandTokens).mapNotNullValues { (_, brand) -> brand.name }
    }
}
