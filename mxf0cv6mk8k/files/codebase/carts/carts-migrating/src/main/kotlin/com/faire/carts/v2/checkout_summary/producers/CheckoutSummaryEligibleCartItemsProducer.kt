package com.faire.carts.v2.checkout_summary.producers

import com.faire.api.ApiException
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryEligibleCartItemsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        cartItems: List<CartItem>,
        brandStats: Map<Token<BRAND>, BrandStats>,
    ): List<CartItem> {
        return cartItems.groupBy { it.brandToken!!.toToken<BRAND>() }.flatMap { (brandToken, brandCartItems) ->
            val stats = brandStats[brandToken] ?: throw ApiException.notFound("BrandCart for $brandToken not found.")
            if (stats.brandState != BrandCartV2.State.READY_FOR_CHECKOUT) return@flatMap listOf()
            brandCartItems.filter(stats::isAboveMinimum)
        }
    }
}
