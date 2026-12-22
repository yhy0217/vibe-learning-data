package com.faire.brand.promos.producers

import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsFaireFundedPromoProducer @Inject internal constructor(
    private val faireFundedPromoService: FaireFundedPromoService,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        cartBrands: Map<Token<BRAND>, CartBrand>,
    ): Map<Token<BRAND>, FaireFundedPromo> {
        return faireFundedPromoService.getFaireFundedPromos(
            brands = cartBrands.values.map { it.toFaireFundedPromoBrand() },
            retailer = cartRetailer.toFaireFundedPromoRetailer(),
            excludeLevelDiscounts = setOf(),
        )
    }
}
