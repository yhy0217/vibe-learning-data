package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

/**
 * Standalone producer graph that exposes the runtime cart-item availability decision to
 * non-producer callers (DB-query paths, services). Internally delegates to
 * [CartItemAvailabilityComposite] with loaders that hit the flattened product/option tables
 * directly — locale-aware caches are not needed for inventory/state fields.
 */
@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartItemAvailabilityExecutor
@Dependency(CartItemAvailabilityComposite::class)
@Dependency(CartItemAvailabilityProductOptionsProducer::class)
@Dependency(CartItemAvailabilityProductsProducer::class)
internal interface CartItemUnavailableStatusGraph : Producer {
    @Produces
    fun produces(
        items: List<CartItemForAvailabilityCheck>,
    ): Map<Token<CART_ITEM>, UnavailableReason>
}
