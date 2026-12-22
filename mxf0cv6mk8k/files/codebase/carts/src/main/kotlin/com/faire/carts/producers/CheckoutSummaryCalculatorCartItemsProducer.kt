package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryEligibleCartItems
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryCalculatorCartItemsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @CheckoutSummaryEligibleCartItems cartItems: List<CartItem>,
    ): List<CartItem> {
        val cartItemsByBrandToken = cartItems.groupBy { it.brandToken }
        return paginatedBrandCartsData.brandCarts.flatMap { brandCartData ->
            val brandToken = brandCartData.brandCart?.brandToken ?: return@flatMap listOf()
            cartItemsByBrandToken[brandToken].orEmpty()
        }
    }
}
