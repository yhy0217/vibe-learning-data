package com.faire.carts.v2.cart_summary

import com.faire.common.filterNotNullValues
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryRequestedShipDatesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        brandCarts: List<BrandCart>,
    ): Map<String, Long> {
        return brandCarts
            .associateBy({ it.brandToken!! }) { it.requestedShipDate }
            .filterNotNullValues()
    }
}
