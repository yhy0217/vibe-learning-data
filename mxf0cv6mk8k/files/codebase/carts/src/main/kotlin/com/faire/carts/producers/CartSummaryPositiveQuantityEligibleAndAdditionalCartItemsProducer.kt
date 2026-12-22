package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.PositiveQuantityBrandStats
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.cart_summary.CartSummaryEligibleAndAdditionalCartItemsProducer
import com.faire.carts.v2.cart_summary.EligibleAndAdditionalCartItems
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFaireSourceCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryPositiveQuantityEligibleAndAdditionalCartItemsProducer @Inject constructor(
    private val cartSummaryEligibleAndAdditionalCartItemsProducer: CartSummaryEligibleAndAdditionalCartItemsProducer,
) : Producer {
    @Produces
    fun produce(
        cartItems: List<CartItem>,
        @PositiveQuantityBrandStats brandStats: Map<Token<BRAND>, BrandStats>,
        @CartSummaryIsFaireSourceCart isFaireSourceCart: Boolean,
    ): EligibleAndAdditionalCartItems {
        return cartSummaryEligibleAndAdditionalCartItemsProducer.produce(
            cartItems = cartItems,
            brandStats = brandStats,
            isFaireSourceCart = isFaireSourceCart,
        )
    }
}
