package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.CartItemQueries
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemsWithoutProductFieldsProducer @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): List<CartItemWithoutProductFields> {
        val brandTokensToLoad = paginatedBrandCartsData.brandCarts.mapNotNull {
            it.brandCart?.brandToken?.toToken<BRAND>()
        }
        if (brandTokensToLoad.isEmpty()) return listOf()

        return transactor.callPrimaryReadOnly { session ->
            val dbCartItems = CartItemQueries.getCartItems(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                brandTokens = brandTokensToLoad,
            ).sortedByDescending { it.addedToCartAt }

            wireAdapter.toWire(dbCartItems)
        }
    }
}
