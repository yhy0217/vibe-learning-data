package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireSourceCartBrandsProducer @Inject internal constructor(
    private val cartBrandLoader: CartBrandLoader,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
    ): Map<Token<TokenType.BRAND>, CartBrand> {
        return cartBrandLoader.loadCartBrands(
            brandTokens = paginatedBrandCartsData.brandCarts.map { it.brandCart!!.brandToken!!.toToken() },
            allowStale = true,
        )
    }
}
