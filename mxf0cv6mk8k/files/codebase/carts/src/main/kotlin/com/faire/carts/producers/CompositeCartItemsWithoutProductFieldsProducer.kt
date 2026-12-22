package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.PositiveQuantityCartItems
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields

@Dependency(AllCartItemsWithoutProductFieldsProducer::class)
@Dependency(AutoRemovedCartItemsWithoutProductFieldsProducer::class, AutoRemovedCartItems::class)
@Dependency(CartItemsWithoutProductFieldsProducer::class, PositiveQuantityCartItems::class)
internal interface CompositeCartItemsWithoutProductFieldsProducer : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): List<CartItemWithoutProductFields>
}
