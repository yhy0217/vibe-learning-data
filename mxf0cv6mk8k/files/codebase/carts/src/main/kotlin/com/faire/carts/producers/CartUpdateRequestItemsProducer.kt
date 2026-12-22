package com.faire.carts.producers

import com.faire.carts.v2.CartUpdateRequestItemsMerger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdateRequestItemsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(request: CartUpdateRequest): List<CartItemForUpdate> {
        return CartUpdateRequestItemsMerger.merge(request.cartItemsForUpdate, request.brandCartsForUpdate)
    }
}
