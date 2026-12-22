package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.checkout_summary.qualifiers.CheckoutSummaryEligibleCartItems
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The brands of the cart items being checked out, matching the eligible brands the monolith checkout summary passes to
 * its graph.
 */
@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryEligibleBrandsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        cartBrands: Map<Token<BRAND>, CartBrand>,
        @CheckoutSummaryEligibleCartItems cartItems: List<CartItem>,
    ): Map<Token<BRAND>, Brand> {
        val eligibleBrandTokens = cartItems.mapNotNullToSet { it.brandToken?.toToken<BRAND>() }
        return cartBrands.filterKeys { it in eligibleBrandTokens }.mapValues { (_, cartBrand) -> cartBrand.toBrandProto() }
    }
}
