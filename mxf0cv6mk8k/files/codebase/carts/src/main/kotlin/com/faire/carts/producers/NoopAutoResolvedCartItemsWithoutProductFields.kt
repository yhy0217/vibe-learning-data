package com.faire.carts.producers

import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NoopAutoResolvedCartItemsWithoutProductFields @Inject constructor() : Producer {
    @Produces
    fun produce(cartItemsWithoutProductFields: List<CartItemWithoutProductFields>): AutoResolvedCartItemsWithoutProductFields {
        return AutoResolvedCartItemsWithoutProductFields(cartItemsWithoutProductFields)
    }
}
