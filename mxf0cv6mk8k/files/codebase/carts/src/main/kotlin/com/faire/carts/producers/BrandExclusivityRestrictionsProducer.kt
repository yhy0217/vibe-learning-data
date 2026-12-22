package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.RadiusCalculator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandExclusivityRestrictionsProducer @Inject internal constructor(
    private val radiusCalculator: RadiusCalculator,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
    ): Set<Token<BRAND>> {
        return radiusCalculator.getRestrictedBrandsForRetailer(cartRetailer.token) ?: setOf()
    }
}
