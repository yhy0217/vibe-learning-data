package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces

/**
 * Composite that owns the runtime cart-item availability decision. Callers assemble a
 * [CartItemForAvailabilityCheck] list (the producer graph adapts CartItemV2; the direct-service
 * path builds refs from its own inputs) and this composite returns the winning unavailable
 * reason per cart item.
 *
 * Grows as more [ResolutionType.ITEM_REMOVED] cases move from persisted resolutions to runtime
 * detection — add a new detector producer here and a new [UnavailableReason] variant.
 */
@Dependency(CartItemAvailabilityPrepacksProducer::class)
@Dependency(UnavailableCartItemsDetectorProducer::class)
internal interface CartItemAvailabilityComposite : Producer {
    @Produces
    fun produces(
        items: List<CartItemForAvailabilityCheck>,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): Map<Token<CART_ITEM>, UnavailableReason>
}
