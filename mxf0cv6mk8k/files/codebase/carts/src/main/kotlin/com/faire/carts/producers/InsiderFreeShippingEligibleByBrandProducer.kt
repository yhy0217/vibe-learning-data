package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FreeShippingReason
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InsiderFreeShippingEligibleByBrandProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        cartBrands: Map<Token<BRAND>, CartBrand>,
        insiderFreeShippingReasons: Map<Token<BRAND>, FreeShippingReason>,
    ): Map<Token<BRAND>, Boolean> {
        return cartBrands.keys.associateWith { it in insiderFreeShippingReasons }
    }
}
