package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.brandToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandCartsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsData,
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        cartItems: List<CartItem>,
    ): List<BrandCart> {
        val memberBrandTokens = cartItemsWithoutProductFields.mapToSet { it.brandToken }
        val cartItemsByBrandToken = cartItems.groupBy { it.brandToken!!.toToken<BRAND>() }

        return paginatedBrandCartsData.brandCarts.mapNotNull { brandCartData ->
            val brandCart = brandCartData.brandCart!!
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            if (brandToken !in memberBrandTokens) return@mapNotNull null
            brandCart.copy(items = cartItemsByBrandToken[brandToken].orEmpty())
        }
    }
}
