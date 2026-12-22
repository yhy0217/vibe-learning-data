package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.protos.brandToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartBrandsProducer @Inject internal constructor(
    private val cartBrandLoader: CartBrandLoader,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsData,
    ): Map<Token<BRAND>, CartBrand> {
        return cartBrandLoader.loadCartBrands(
            brandTokens = paginatedBrandCartsData.brandCarts.mapNotNullToSet { it.brandCart?.brandToken?.toToken() },
            allowStale = true,
        )
    }
}
