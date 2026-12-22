package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFaireSourceCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryEligibleAndAdditionalCartItemsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        cartItems: List<CartItem>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        @CartSummaryIsFaireSourceCart isFaireSourceCart: Boolean,
    ): EligibleAndAdditionalCartItems {
        // For Faire Source, brand carts BELOW_MINIMUM are returned, since the cart summary
        // is displayed even when the Faire Source cart is below the cross-brand minimum.
        val eligibleStates = if (isFaireSourceCart) {
            setOf(BrandCartV2.State.READY_FOR_CHECKOUT, BrandCartV2.State.BELOW_MINIMUM)
        } else {
            setOf(BrandCartV2.State.READY_FOR_CHECKOUT)
        }

        val eligibleBrandTokens = brandStats
            .asSequence()
            .filter { it.value.brandState in eligibleStates }
            .mapToSet { it.key }

        val (eligibleCartItems, additionalCartItems) = cartItems
            .partition { it.brandToken!!.toToken() in eligibleBrandTokens }

        val filteredEligibleCartItems = eligibleCartItems.filter { cartItem ->
            val stats = brandStats.getValue(cartItem.brandToken!!.toToken<BRAND>())
            stats.brandState != BrandCartV2.State.READY_FOR_CHECKOUT || stats.isAboveMinimum(cartItem)
        }

        return EligibleAndAdditionalCartItems(filteredEligibleCartItems, additionalCartItems)
    }
}
