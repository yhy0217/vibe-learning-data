package com.faire.carts.producers

import com.faire.carts.UpdateRequestBrandCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CartUpdateBrandTokens(
    val brandTokens: Set<Token<BRAND>>,
)

@Singleton
internal class CartUpdateBrandTokensProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        productData: CartUpdateProductData,
        requestedShipDates: Map<Token<BRAND>, Long>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
    ): CartUpdateBrandTokens {
        // The client can either be updating a product, or updating a requested ship date for a brand that's already
        // in the cart.
        return CartUpdateBrandTokens(
            brandTokens = productData.productOptionTokenToProductOption.values.mapToSet { it.brandToken } +
                requestedShipDates.keys +
                brandCartsToModify.mapNotNull { it.brandToken },
        )
    }
}
