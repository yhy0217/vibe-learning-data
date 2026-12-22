package com.faire.retailers.insider.producers

import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.retailers.free_shipping.FreeShippingChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FreeShippingStatusProducer @Inject constructor(
    private val freeShippingChecker: FreeShippingChecker,
) : Producer {
    @Produces
    fun produces(
        cartBrands: Map<Token<BRAND>, CartBrand>,
        cartRetailer: CartRetailer,
    ): Map<Token<BRAND>, List<FreeShippingStatus>> {
        return freeShippingChecker.getBrandDependentFreeShippingStatusWithPromoCodeBrands(
            retailer = cartRetailer.toPromoCodeRetailer(),
            brands = cartBrands.values.map { it.toPromoCodeBrand() },
        )
    }
}
