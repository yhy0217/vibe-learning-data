package com.faire.carts.availability

import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Adapter that converts cart items from the producer graph into the input shape consumed by
 * the availability composite.
 */
@Singleton
internal class CartItemsForAvailabilityCheckProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) cartItems: List<CartItem>,
    ): List<CartItemForAvailabilityCheck> {
        return cartItems.map { it.toAvailabilityCheck() }
    }
}
