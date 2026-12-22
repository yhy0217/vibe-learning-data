package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartTokenByBrandTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produce(paginatedBrandCartsData: PaginatedBrandCartsData): Map<Token<BRAND>, Token<BRAND_CART>> {
        return paginatedBrandCartsData.brandCarts.mapNotNull { brandCartWithoutItemsField ->
            val brandCart = brandCartWithoutItemsField.brandCart ?: return@mapNotNull null
            val brandToken = brandCart.brandToken?.toToken<BRAND>() ?: return@mapNotNull null
            val brandCartToken = brandCart.token?.toToken<BRAND_CART>() ?: return@mapNotNull null

            brandToken to brandCartToken
        }.toMap()
    }
}
