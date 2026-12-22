package com.faire.carts.producers

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandRestriction
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandRestrictionsProducer @Inject constructor(
    private val brandRestrictionRules: BrandRestrictionRules,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        cartBrands: Map<Token<BRAND>, CartBrand>,
    ): Map<Token<BRAND>, Set<BrandRestriction>> {
        return brandRestrictionRules.getRetailerRestrictionsWithRetailer(
            brandRestrictionsRetailer = cartRetailer.toBrandRestrictionsRetailer(),
            brandTokens = cartBrands.keys,
        ).mapValues { it.value.toSet() }
    }
}
