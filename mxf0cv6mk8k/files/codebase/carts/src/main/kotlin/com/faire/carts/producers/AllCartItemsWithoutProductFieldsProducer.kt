package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.PositiveQuantityCartItems
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AllCartItemsWithoutProductFieldsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @PositiveQuantityCartItems positiveQuantityCartItems: List<CartItemWithoutProductFields>,
        @AutoRemovedCartItems autoRemovedCartItems: List<CartItemWithoutProductFields>,
    ): List<CartItemWithoutProductFields> {
        return positiveQuantityCartItems + autoRemovedCartItems
    }
}
