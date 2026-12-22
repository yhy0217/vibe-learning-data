package com.faire.brands.producers

import com.faire.brand.BrandMinimums
import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandMinimumsRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): BrandMinimums.BrandMinimumsRetailer? {
        return cartRetailer.toBrandMinimumsRetailer()
    }
}
