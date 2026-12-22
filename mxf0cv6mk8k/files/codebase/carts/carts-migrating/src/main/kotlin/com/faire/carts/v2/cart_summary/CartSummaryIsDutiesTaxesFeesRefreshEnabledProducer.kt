package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.LoadStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
class CartSummaryIsDutiesTaxesFeesRefreshEnabledProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        loadStrategy: LoadStrategy?,
    ): Boolean {
        if (loadStrategy != LoadStrategy.FULL) return false
        return true
    }
}
