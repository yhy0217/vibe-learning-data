package com.faire.carts.producers

import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.v2.toUpdateRequestBrandCarts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdateRequestBrandCartsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(request: CartUpdateRequest): List<UpdateRequestBrandCart> {
        return request.brandCartsForUpdate.toUpdateRequestBrandCarts()
    }
}
