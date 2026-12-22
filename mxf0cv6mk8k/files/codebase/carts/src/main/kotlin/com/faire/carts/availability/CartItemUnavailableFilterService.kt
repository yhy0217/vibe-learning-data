package com.faire.carts.availability

import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Non-producer entry point for runtime cart-item availability checks. Delegates to
 * [CartItemUnavailableStatusGraph] so direct-DB callers share the exact same decision logic,
 * loaders, and setting gate as the producer-graph path.
 */
@Singleton
internal class CartItemUnavailableFilterService @Inject constructor(
    private val unavailableCartItemProducerGraph: CartItemUnavailableStatusGraph,
) {
    fun getFilter(items: Collection<CartItemForAvailabilityCheck>): AvailabilityFilter {
        if (items.isEmpty()) return AvailabilityFilter.NONE

        val reasonsByCartItem = unavailableCartItemProducerGraph.produces(items = items.toList())

        return AvailabilityFilter.unavailable(items = items, reasonsByCartItem = reasonsByCartItem)
    }
}
